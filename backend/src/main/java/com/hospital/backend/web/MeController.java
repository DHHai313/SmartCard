package com.hospital.backend.web;

import com.hospital.backend.card.CommandService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import com.hospital.contract.CardProfile;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Bệnh nhân. Không hàm nào nhận mã bệnh nhân từ trình duyệt, nên không thể xem của người khác. */
@RestController
@RequestMapping("/api/me")
public class MeController {
    private final PatientService patients;
    private final ViewService views;
    private final CommandService commands;

    public MeController(PatientService patients, ViewService views, CommandService commands) {
        this.patients = patients;
        this.views = views;
        this.commands = commands;
    }

    @GetMapping("/profile")
    public CardProfile profile(@AuthenticationPrincipal Actor me) {
        return patients.profile(me.patientId());
    }

    @GetMapping("/visits")
    public List<Map<String, Object>> visits(@AuthenticationPrincipal Actor me) {
        return views.visitsOf(me.patientId());
    }

    @GetMapping("/wallet")
    public Map<String, Object> wallet(@AuthenticationPrincipal Actor me) {
        return views.walletOf(me.patientId());
    }

    @PostMapping("/card/lock")
    public void lock(@AuthenticationPrincipal Actor me) {
        commands.setLocked(me.username(), true, me.username());
    }
}
