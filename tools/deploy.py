#!/usr/bin/env python3
"""Install Tap to Snooze on a development kiosk and read its readings through the KS remote API.

Addresses and credentials come only from the .env file in the repository root, which git ignores. The token and
password are never printed. Only hosts listed in KS_ALLOWED_HOSTS (comma separated) are accepted.
The default device uses KS_HOST, KS_PORT, KS_HTTPS and KS_PASSWORD. --device NAME uses KS_<NAME>_HOST and so on,
with KS_PASSWORD when KS_<NAME>_PASSWORD is not set.

Usage:
  python3 tools/deploy.py info                 # app version and model of the kiosk
  python3 tools/deploy.py install [ZIP]        # install the newest dist/*.zip (or ZIP) and enable the plugin
  python3 tools/deploy.py state                # installed state of this plugin
  python3 tools/deploy.py readings [--watch S] # print the plugin's readings, optionally every S seconds
  python3 tools/deploy.py configure KEY=VALUE  # change plugin settings (patch)
  python3 tools/deploy.py run COMMAND          # run a plugin command (the plugin has none now)
  python3 tools/deploy.py readings --watch 0.5 --label tap-top
                                               # also append new tap log lines to measurements/onsets.csv
                                               # and tap detector onsets to measurements/onsets.csv
"""
import argparse
import base64
import csv
import re
import json
import ssl
import sys
import time
from pathlib import Path
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
PLUGIN_ID = 'ks-tap-snooze'
DEFAULT_DEVICE = 'test'


def prefix_of(device):
    """The .env key prefix of a device's address, port, HTTPS flag and password."""
    if device == DEFAULT_DEVICE:
        return 'KS_'
    if not re.fullmatch(r'[a-z][a-z0-9_]{0,30}', device):
        raise SystemExit('A device name is lowercase letters, digits and _.')
    return 'KS_' + device.upper() + '_'


def load_env(device=DEFAULT_DEVICE):
    path = ROOT / '.env'
    if not path.exists():
        raise SystemExit('Missing .env. Copy the placeholders and fill in KS_PASSWORD.')
    values = {}
    for line in path.read_text(encoding='utf-8').splitlines():
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        key, value = line.split('=', 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    prefix = prefix_of(device)
    allowed = {h.strip() for h in values.get('KS_ALLOWED_HOSTS', '').split(',') if h.strip()}
    chosen = {name: values.get(prefix + name, '') for name in ('HOST', 'PORT', 'HTTPS', 'PASSWORD')}
    if not chosen['PASSWORD']:
        chosen['PASSWORD'] = values.get('KS_PASSWORD', '')
    if not chosen['HOST'] or chosen['HOST'] not in allowed:
        raise SystemExit(f'{prefix}HOST must be one of KS_ALLOWED_HOSTS in .env.')
    if not chosen['PASSWORD'] or chosen['PASSWORD'] == 'CHANGE_ME':
        raise SystemExit(f'Set {prefix}PASSWORD in .env first.')
    return {'KS_' + name: value for name, value in chosen.items() if value}


class Kiosk:
    def __init__(self, env):
        scheme = 'https' if env.get('KS_HTTPS') == '1' else 'http'
        self.base = f"{scheme}://{env['KS_HOST']}:{env.get('KS_PORT', '2324')}"
        self.context = ssl._create_unverified_context() if scheme == 'https' else None  # device's self-signed cert
        self.token = None
        self.token = self.request('POST', '/api/login', {'password': env['KS_PASSWORD']})['token']

    def request(self, method, path, body=None, timeout=20):
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(self.base + path, data=data, method=method)
        req.add_header('Content-Type', 'application/json')
        if self.token:
            req.add_header('Authorization', 'Bearer ' + self.token)
        try:
            with urllib.request.urlopen(req, timeout=timeout, context=self.context) as response:
                raw = response.read()
        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors='replace')[:500]
            raise SystemExit(f'{method} {path} failed: HTTP {error.code} {detail}') from None
        except urllib.error.URLError as error:
            raise SystemExit(f'{method} {path} failed: {error.reason}') from None
        return json.loads(raw) if raw else None

    def command(self, name, params=None, timeout=20):
        return self.request('POST', f'/api/commands/{name}', params or {}, timeout)


def unwrap(result):
    """Command responses are {ok, data?, error?} (kiosk-satellite app/lib/core/command_registry.dart)."""
    if isinstance(result, dict) and 'ok' in result:
        if not result['ok']:
            raise SystemExit(f"Command failed: {result.get('error')}")
        return result.get('data')
    return result


def newest_zip():
    zips = sorted((ROOT / 'dist').glob(f'{PLUGIN_ID}-*.zip'), key=lambda p: p.stat().st_mtime)
    if not zips:
        raise SystemExit('No dist/*.zip. Run python3 tools/build.py --android-platform 35 first.')
    return zips[-1]


ONSET = re.compile(
    r'T(?P<seq>\d+) (?P<clock>\S+) lv(?P<level>-?[\d.]+) j(?P<jump>-?[\d.]+) '
    r'R(?P<r0>[-+]?\d+)/(?P<r1>[-+]?\d+)/(?P<r2>[-+]?\d+)/(?P<r3>[-+]?\d+) (?P<verdict>.*)')
ONSET_FIELDS = ['label', 'seq', 'clock', 'level', 'jump', 'r0', 'r1', 'r2', 'r3', 'verdict']


class OnsetRecorder:
    """Appends onsets seen in the Tap log reading to a CSV, each once. Derived numbers only, no audio."""

    def __init__(self, label):
        self.label = label
        self.path = ROOT / 'measurements' / 'onsets.csv'
        self.path.parent.mkdir(exist_ok=True)
        self.seen = set()

    def add(self, readings):
        by_key = {r.get('key'): r.get('state') for r in readings}
        rows = []
        for line in (by_key.get('tap_log') or '').splitlines():
            m = ONSET.match(line.strip())
            if not m:
                continue
            # The tap log outlives a ring and each ring counts from 1 again, so the time tells lines apart.
            key = (m['seq'], m['clock'])
            if key in self.seen:
                continue
            self.seen.add(key)
            row = m.groupdict()
            row['label'] = self.label
            rows.append(row)
        if not rows:
            return 0
        fresh = not self.path.exists()
        with self.path.open('a', newline='') as f:
            writer = csv.DictWriter(f, ONSET_FIELDS)
            if fresh:
                writer.writeheader()
            writer.writerows(rows)
        return len(rows)


def show_readings(kiosk, recorder=None):
    readings = unwrap(kiosk.command('getPluginReadings', {'id': PLUGIN_ID}))
    if not readings:
        print('(no readings)')
        return
    if recorder:
        recorder.add(readings)
    width = max(len(str(r.get('name', r.get('key')))) for r in readings)
    for r in readings:
        state = r.get('state')
        unit = r.get('unit') or ''
        value = f"{state}{' ' + unit if unit and state is not None else ''}"
        value = value.replace('\n', '\n' + ' ' * (width + 2))
        print(f"{str(r.get('name', r.get('key'))).ljust(width)}  {value}")


def parse_value(text):
    try:
        return json.loads(text)
    except ValueError:
        return text


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--device', default=DEFAULT_DEVICE,
                        help='a device configured in .env as KS_<NAME>_HOST; test (KS_HOST) by default')
    sub = parser.add_subparsers(dest='action', required=True)
    sub.add_parser('info')
    install = sub.add_parser('install')
    install.add_argument('zip', nargs='?')
    sub.add_parser('state')
    readings = sub.add_parser('readings')
    readings.add_argument('--watch', type=float, metavar='SECONDS')
    readings.add_argument('--label', help='scenario name; new tap log lines go to measurements/onsets.csv (needs Tap log on)')
    run = sub.add_parser('run')
    run.add_argument('command')
    configure = sub.add_parser('configure')
    configure.add_argument('values', nargs='+', metavar='KEY=VALUE')
    args = parser.parse_args()

    kiosk = Kiosk(load_env(args.device))
    if args.action == 'info':
        info = kiosk.request('GET', '/api/info')
        keep = ['name', 'model', 'appVersion', 'version', 'buildNumber', 'osVersion', 'sdkInt']
        print(json.dumps({k: info[k] for k in keep if isinstance(info, dict) and k in info} or info, indent=2))
    elif args.action == 'install':
        package = Path(args.zip) if args.zip else newest_zip()
        print(f'Installing {package.name} on {kiosk.base} ...')
        data = base64.b64encode(package.read_bytes()).decode()
        installed = unwrap(kiosk.command('installPlugin', {'data': data, 'trusted': True}, timeout=60))
        print(f"Installed {installed.get('id')} {installed.get('version')}" if isinstance(installed, dict) else 'Installed')
        unwrap(kiosk.command('enablePlugin', {'id': PLUGIN_ID}))
        print('Enabled')
    elif args.action == 'state':
        plugins = unwrap(kiosk.command('listPlugins'))
        if isinstance(plugins, dict):
            plugins = plugins.get('plugins', plugins)
        mine = [p for p in plugins if isinstance(p, dict) and p.get('id') == PLUGIN_ID] if isinstance(plugins, list) else plugins
        print(json.dumps(mine, indent=2))
    elif args.action == 'configure':
        values = {}
        for item in args.values:
            key, _, value = item.partition('=')
            values[key] = parse_value(value)
        unwrap(kiosk.command('configurePlugin', {'id': PLUGIN_ID, 'values': values, 'patch': True}))
        print('Configured: ' + ', '.join(f'{k}={v}' for k, v in values.items()))
    elif args.action == 'run':
        unwrap(kiosk.command('runPluginCommand', {'id': PLUGIN_ID, 'command': args.command}))
        print(f'Ran {args.command}')
    elif args.action == 'readings':
        recorder = OnsetRecorder(args.label) if args.label else None
        while True:
            if args.watch:
                print('\033[2J\033[H' + time.strftime('%H:%M:%S') + (f'  label={args.label}' if args.label else ''))
            show_readings(kiosk, recorder)
            if not args.watch:
                break
            time.sleep(args.watch)


if __name__ == '__main__':
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
