// SPDX-License-Identifier: Apache-2.0
// Draws assets/icon.png: an alarm clock with tap ripples above it and a "z z" for snoozing.
// Run from the repository root with JDK 11 or newer: java tools/MakeIcon.java
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class MakeIcon {
    static final Color NIGHT = new Color(0x2a2f7a);
    static final Color DUSK = new Color(0x5b3fa8);
    static final Color AMBER = new Color(0xffb627);
    static final Color CREAM = new Color(0xfff8e6);
    static final Color CREAM_LOW = new Color(0xffe2a8);

    public static void main(String[] args) throws Exception {
        int size = 256;
        // Drawn four times larger and scaled down, for smooth edges.
        int s = 4;
        BufferedImage big = new BufferedImage(size * s, size * s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = big.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(s, s);

        RoundRectangle2D tile = new RoundRectangle2D.Double(8, 8, 240, 240, 104, 104);
        g.setPaint(new GradientPaint(8, 8, NIGHT, 248, 248, DUSK));
        g.fill(tile);
        g.setPaint(new RadialGradientPaint(128, 150, 130, new float[] {0f, 1f},
                new Color[] {new Color(255, 255, 255, 46), new Color(255, 255, 255, 0)}));
        g.fill(tile);

        // Tap ripples where the hand lands.
        g.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(AMBER);
        g.draw(new Arc2D.Double(98, 46, 60, 36, 30, 120, Arc2D.OPEN));
        g.setColor(new Color(255, 255, 255, 120));
        g.setStroke(new BasicStroke(7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(80, 30, 96, 52, 35, 110, Arc2D.OPEN));

        // Bells.
        g.setColor(AMBER);
        java.awt.geom.AffineTransform base = g.getTransform();
        for (int side = -1; side <= 1; side += 2) {
            g.setTransform(base);
            g.rotate(Math.toRadians(side * 38), 128, 146);
            g.fill(new Arc2D.Double(104, 52, 48, 40, 0, 180, Arc2D.CHORD));
            g.fill(new RoundRectangle2D.Double(104, 70, 48, 6, 6, 6));
            g.fill(new RoundRectangle2D.Double(123, 72, 10, 12, 4, 4));
        }
        g.setTransform(base);

        // Legs.
        g.setStroke(new BasicStroke(10, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(90, 200, 78, 220));
        g.draw(new Line2D.Double(166, 200, 178, 220));

        // Body and face, with a thin gap that sets the bells apart.
        g.setColor(new Color(0x3b3590));
        g.fill(new Ellipse2D.Double(52, 70, 152, 152));
        g.setColor(AMBER);
        g.fill(new Ellipse2D.Double(58, 76, 140, 140));
        g.setPaint(new GradientPaint(0, 89, CREAM, 0, 203, CREAM_LOW));
        g.fill(new Ellipse2D.Double(71, 89, 114, 114));

        // Hands at ten past twelve.
        g.setColor(NIGHT);
        g.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(128, 146, 128, 112));
        g.draw(new Line2D.Double(128, 146, 152, 158));
        g.fill(new Ellipse2D.Double(121, 139, 14, 14));

        // z z
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 34));
        g.drawString("z", 198, 120);
        g.setColor(new Color(255, 255, 255, 200));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
        g.drawString("z", 218, 94);
        g.dispose();

        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D o = out.createGraphics();
        o.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        o.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        o.drawImage(big.getScaledInstance(size, size, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
        o.dispose();
        File file = new File(args.length > 0 ? args[0] : "assets/icon.png");
        file.getParentFile().mkdirs();
        ImageIO.write(out, "png", file);
        System.out.println("Wrote " + file + " (" + file.length() + " bytes)");
    }
}
