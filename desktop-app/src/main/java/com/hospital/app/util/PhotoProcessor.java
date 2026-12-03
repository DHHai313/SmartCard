package com.hospital.app.util;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

public final class PhotoProcessor {
    public static final int MAX_BYTES = 6144;
    private static final int[] SIZES = {128, 112, 96, 80};

    private PhotoProcessor() {
    }

    public static byte[] toCardJpeg(BufferedImage src) throws IOException {
        if (src == null) {
            throw new IOException("Ảnh đầu vào rỗng");
        }
        for (int size : SIZES) {
            BufferedImage sq = cropSquare(src, size);
            for (float q = 0.80f; q >= 0.30f; q -= 0.10f) {
                byte[] jpg = encode(sq, q);
                if (jpg.length <= MAX_BYTES) {
                    return jpg;
                }
            }
        }
        throw new IOException("Không nén được ảnh xuống " + MAX_BYTES + " byte");
    }

    public static BufferedImage fromJpegBytes(byte[] jpeg) throws IOException {
        if (jpeg == null || jpeg.length == 0) {
            return null;
        }
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    private static BufferedImage cropSquare(BufferedImage src, int size) {
        int side = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - side) / 2;
        int y = (src.getHeight() - side) / 2;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size, size);
        g.drawImage(src, 0, 0, size, size, x, y, x + side, y + side, null);
        g.dispose();
        return out;
    }

    private static byte[] encode(BufferedImage img, float quality) throws IOException {
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(quality);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(bos)) {
            w.setOutput(ios);
            w.write(null, new IIOImage(img, null, null), p);
        } finally {
            w.dispose();
        }
        return bos.toByteArray();
    }
}
