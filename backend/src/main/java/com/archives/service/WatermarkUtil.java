package com.archives.service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** 图片下载水印工具（仅当 archive.watermark.on-download=true 时启用，避免破坏原件存档效力）。 */
public final class WatermarkUtil {
    private WatermarkUtil() {}

    public static byte[] applyImageWatermark(byte[] imageBytes, String ext, String text) throws IOException {
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (src == null) return imageBytes;

        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int fontSize = Math.max(20, src.getWidth() / 48);
            g.setFont(new Font("Microsoft YaHei", Font.BOLD, fontSize));
            g.setColor(new Color(80, 90, 140, 52));

            AffineTransform orig = g.getTransform();
            int stepX = fontSize * 16;
            int stepY = fontSize * 9;
            for (int y = -src.getHeight(); y < src.getHeight() * 2; y += stepY) {
                for (int x = -src.getWidth(); x < src.getWidth() * 2; x += stepX) {
                    g.setTransform(orig);
                    g.rotate(Math.toRadians(-24), x, y);
                    g.drawString(text, x, y);
                }
            }
            g.setTransform(orig);
        } finally {
            g.dispose();
        }

        String format = ("png".equalsIgnoreCase(ext)) ? "png" : "jpg";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(out, format, baos);
        return baos.toByteArray();
    }
}
