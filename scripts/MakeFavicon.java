import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Makes the browser-tab icon from the Linagora logo: a square crop around the "O" of the wide logo,
 * scaled to 64x64. Usage: java scripts/MakeFavicon.java
 */
public class MakeFavicon {
    // Centre and side of the square crop, in pixels of linagora.png (496 x 116).
    // The "O" spans columns 281 to 344 (found by scanning the white columns), so its centre is 313.
    static final int CENTRE_X = 313;
    static final int CENTRE_Y = 58;
    static final int SIDE = 70;

    /** Optional arguments: centre x, centre y, side (to adjust the crop). */
    public static void main(String[] args) throws Exception {
        int centreX = args.length > 0 ? Integer.parseInt(args[0]) : CENTRE_X;
        int centreY = args.length > 1 ? Integer.parseInt(args[1]) : CENTRE_Y;
        int side = args.length > 2 ? Integer.parseInt(args[2]) : SIDE;
        BufferedImage logo = ImageIO.read(new File("src/main/resources/static/brand/linagora.png"));
        BufferedImage crop = logo.getSubimage(centreX - side / 2, centreY - side / 2, side, side);
        BufferedImage icon = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = icon.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        // A margin of the logo's own red around the "O" (colour sampled on the left edge of the badge).
        g.setColor(new java.awt.Color(logo.getRGB(10, 58), true));
        g.fillRect(0, 0, 64, 64);
        g.drawImage(crop, 6, 6, 52, 52, null);
        g.dispose();
        ImageIO.write(icon, "png", new File("src/main/resources/static/brand/favicon.png"));
        System.out.println("favicon.png written");
    }
}
