"""Enforce the project's hard rules on the source tree.

1. The plugin only snoozes a ring or ends a sunrise (the alarm then still rings): it may run only allow-listed KS commands, and the names of the
   alarm commands that end or skip an alarm must not appear anywhere in our code or tests.
   They are assembled from fragments here so this file does not contain them either.
2. No network access from the plugin.
3. No file output from the plugin (audio is never stored).
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
ALLOWED_COMMANDS = {'getAlarmState', 'snoozeAlarm', 'sayAlarm', 'getDeviceInfo', 'getHostApi', 'getWakeWordState',
                    'endAlarmSunrise'}
FORBIDDEN_WORDS = ['st' + 'opAlarm', 'sk' + 'ipNextAlarm']
FORBIDDEN_IN_PLUGIN = [
    r'\bjava\.net\b', r'\bjavax\.net\b', r'\bokhttp', r'HttpURLConnection', r'\bSocket\b', r'\bURL\s*\(',
    r'FileOutputStream', r'RandomAccessFile', r'FileWriter', r'\bFiles\.write', r'MediaRecorder\s*\(',
    r'dataDirectory\s*\(',
]


def own_files():
    for folder in ['src', 'tests', 'tools']:
        for path in (ROOT / folder).rglob('*'):
            if path.is_file() and path.suffix in {'.java', '.py'} and path.name != 'test_guardrails.py':
                yield path


class GuardrailTest(unittest.TestCase):
    def test_forbidden_alarm_commands_never_appear(self):
        for path in [*own_files(), ROOT / 'kiosk-satellite-plugin.json']:
            text = path.read_text(encoding='utf-8')
            for word in FORBIDDEN_WORDS:
                self.assertNotIn(word, text, f'{path.relative_to(ROOT)} mentions a forbidden alarm command')

    def test_only_allow_listed_commands_are_executed(self):
        for path in (ROOT / 'src').rglob('*.java'):
            text = path.read_text(encoding='utf-8')
            for name in re.findall(r'executeCommand\(\s*"([^"]+)"', text):
                self.assertIn(name, ALLOWED_COMMANDS, f'{path.relative_to(ROOT)} runs {name}')
            # A command name passed through a variable would dodge the check above.
            self.assertNotRegex(text, r'executeCommand\(\s*[^"\s]', f'{path.relative_to(ROOT)} passes a non-literal command')

    def test_no_network_or_file_output_in_plugin(self):
        for path in (ROOT / 'src').rglob('*.java'):
            text = path.read_text(encoding='utf-8')
            for pattern in FORBIDDEN_IN_PLUGIN:
                self.assertIsNone(re.search(pattern, text), f'{path.relative_to(ROOT)} matches {pattern}')


if __name__ == '__main__':
    unittest.main()
