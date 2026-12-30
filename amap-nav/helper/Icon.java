import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class Icon {
    public static void main(String[] args) throws Exception {
        BufferedImage icon = new BufferedImage(192, 192, BufferedImage.TYPE_INT_ARGB);
        Graphics2D canvas = icon.createGraphics();
        canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        canvas.setPaint(new GradientPaint(20, 0, new Color(0x35cfc8), 164, 188, new Color(0x116c94)));
        canvas.fillRoundRect(5, 5, 182, 182, 56, 56);
        canvas.rotate(Math.PI / 7, 96, 96);
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(96, 27);
        arrow.lineTo(152, 148);
        arrow.lineTo(96, 120);
        arrow.lineTo(40, 148);
        arrow.closePath();
        canvas.setColor(Color.WHITE);
        canvas.fill(arrow);
        canvas.setColor(new Color(0xc5fff6));
        canvas.fillPolygon(new int[]{96,96,40}, new int[]{27,120,148}, 3);
        canvas.dispose();
        ImageIO.write(icon, "png", new File(args[0]));
    }
}
