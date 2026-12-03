package com.hospital.app.ui.component;

import com.hospital.app.util.PhotoProcessor;
import net.miginfocom.swing.MigLayout;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;

public class AvatarPanel extends JPanel {

    private static final int BOX_SIZE = 128;

    private final PreviewBox previewBox;
    private final JLabel sizeLabel;
    private final JButton chooseButton;
    private final JButton clearButton;

    private byte[] photoBytes;
    private BufferedImage previewImage;
    private boolean editable = true;
    private Runnable onChangeListener;

    public AvatarPanel() {
        setLayout(new MigLayout("insets 4, wrap 1, alignx center", "[center]", "[]6[]6[]"));
        setOpaque(false);

        previewBox = new PreviewBox();
        sizeLabel = new JLabel("Chưa có ảnh (tối đa 6 KB)", SwingConstants.CENTER);
        sizeLabel.setFont(sizeLabel.getFont().deriveFont(11.5f));
        sizeLabel.setForeground(new Color(90, 102, 118));

        chooseButton = new JButton("Chọn ảnh...");
        clearButton = new JButton("Xóa ảnh");

        JPanel btnRow = new JPanel(new MigLayout("insets 0", "[]6[]"));
        btnRow.setOpaque(false);
        btnRow.add(chooseButton);
        btnRow.add(clearButton);

        add(previewBox);
        add(sizeLabel);
        add(btnRow);

        chooseButton.addActionListener(e -> chooseImageFile());
        clearButton.addActionListener(e -> {
            clear();
            fireChanged();
        });
    }

    public void setOnChangeListener(Runnable listener) {
        this.onChangeListener = listener;
    }

    public void setEditable(boolean editable) {
        this.editable = editable;
        chooseButton.setVisible(editable);
        clearButton.setVisible(editable);
        revalidate();
        repaint();
    }

    public byte[] getPhotoBytes() {
        return photoBytes;
    }

    public void setPhotoBytes(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) {
            clear();
            return;
        }
        try {
            this.previewImage = PhotoProcessor.fromJpegBytes(jpeg);
            this.photoBytes = jpeg;
            double kb = jpeg.length / 1024.0;
            sizeLabel.setText(String.format(Locale.forLanguageTag("vi-VN"), "%.1f KB / 6 KB", kb));
            sizeLabel.setForeground(new Color(22, 128, 61));
            previewBox.repaint();
        } catch (Exception ex) {
            clear();
            sizeLabel.setText("Lỗi hiển thị ảnh");
            sizeLabel.setForeground(new Color(185, 28, 28));
        }
    }

    public void clear() {
        this.photoBytes = null;
        this.previewImage = null;
        sizeLabel.setText("Chưa có ảnh (tối đa 6 KB)");
        sizeLabel.setForeground(new Color(90, 102, 118));
        previewBox.repaint();
    }

    private void chooseImageFile() {
        if (!editable) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn ảnh đại diện bệnh nhân (JPG, PNG)");
        chooser.setFileFilter(new FileNameExtensionFilter("Ảnh (JPG, JPEG, PNG)", "jpg", "jpeg", "png"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        chooseButton.setEnabled(false);
        sizeLabel.setText("Đang nén ảnh...");

        new SwingWorker<byte[], Void>() {
            @Override
            protected byte[] doInBackground() throws Exception {
                BufferedImage src = ImageIO.read(file);
                if (src == null) {
                    throw new IllegalArgumentException("Tệp không phải ảnh hợp lệ.");
                }
                return PhotoProcessor.toCardJpeg(src);
            }

            @Override
            protected void done() {
                chooseButton.setEnabled(true);
                try {
                    byte[] compressed = get();
                    setPhotoBytes(compressed);
                    fireChanged();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(AvatarPanel.this,
                            "Không thể xử lý ảnh: " + cause.getMessage(),
                            "Lỗi ảnh đại diện", JOptionPane.ERROR_MESSAGE);
                    sizeLabel.setText("Chưa chọn được ảnh");
                }
            }
        }.execute();
    }

    private void fireChanged() {
        if (onChangeListener != null) {
            onChangeListener.run();
        }
    }

    private final class PreviewBox extends JPanel {
        PreviewBox() {
            setPreferredSize(new Dimension(BOX_SIZE, BOX_SIZE));
            setMinimumSize(new Dimension(BOX_SIZE, BOX_SIZE));
            setMaximumSize(new Dimension(BOX_SIZE, BOX_SIZE));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

            RoundRectangle2D clip = new RoundRectangle2D.Float(1, 1, BOX_SIZE - 2, BOX_SIZE - 2, 20, 20);
            g2.setColor(new Color(241, 245, 249));
            g2.fill(clip);

            if (previewImage != null) {
                g2.setClip(clip);
                g2.drawImage(previewImage, 1, 1, BOX_SIZE - 2, BOX_SIZE - 2, null);
                g2.setClip(null);
            } else {
                g2.setColor(new Color(148, 163, 184));
                g2.setFont(getFont().deriveFont(Font.PLAIN, 12f));
                String text = "128 × 128";
                int w = g2.getFontMetrics().stringWidth(text);
                g2.drawString(text, (BOX_SIZE - w) / 2, BOX_SIZE / 2 + 4);
            }

            g2.setColor(new Color(203, 213, 225));
            g2.draw(clip);
            g2.dispose();
        }
    }
}
