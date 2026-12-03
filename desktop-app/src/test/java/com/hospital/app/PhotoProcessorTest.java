package com.hospital.app;

import com.hospital.app.util.PhotoProcessor;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhotoProcessorTest {

    @Test
    void compressesLargeNonSquareImageWithin6144Bytes() throws Exception {
        BufferedImage img = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        for (int y = 0; y < 480; y += 8) {
            for (int x = 0; x < 640; x += 8) {
                g.setColor(new Color((x * 3) % 255, (y * 5) % 255, ((x + y) * 7) % 255));
                g.fillRect(x, y, 8, 8);
            }
        }
        g.dispose();

        byte[] jpeg = PhotoProcessor.toCardJpeg(img);
        assertTrue(jpeg.length > 0 && jpeg.length <= PhotoProcessor.MAX_BYTES);

        BufferedImage decoded = PhotoProcessor.fromJpegBytes(jpeg);
        assertNotNull(decoded);
        assertEquals(decoded.getWidth(), decoded.getHeight(), "Ảnh sau xử lý phải là hình vuông");
    }
}
