package com.hospital.app;

import com.formdev.flatlaf.FlatLightLaf;
import com.hospital.app.card.SimulatorTransport;
import com.hospital.app.service.CardAuthService;
import com.hospital.app.service.CardRegistry;
import com.hospital.app.service.LocalCardRegistry;
import com.hospital.app.service.PatientCardService;
import com.hospital.app.ui.MainFrame;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Font;

public class Main {

    public static void main(String[] args) {
        FlatLightLaf.setup();
        UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));
        UIManager.put("Button.arc", 8);
        UIManager.put("Component.arc", 8);
        UIManager.put("TextComponent.arc", 8);

        SwingUtilities.invokeLater(() -> {
            PatientCardService cardService = new PatientCardService(new SimulatorTransport());
            CardRegistry registry = new LocalCardRegistry();
            CardAuthService authService = new CardAuthService(cardService, registry);
            MainFrame frame = new MainFrame(cardService, registry, authService);
            frame.setVisible(true);
        });
    }
}
