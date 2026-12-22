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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Bệnh nhân. Không hàm nào nhận mã bệnh nhân từ trình duyệt, nên không thể xem của người khác. */
@RestController
@RequestMapping("/api/me")
public class MeController {
    public record PinCipher(String cipher) {
    }

    public record CardSelfRequest(String kind, long stationId) {
    }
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

    @GetMapping("/stations")
    public List<Map<String, Object>> stations() {
        return views.stations();
    }

    @GetMapping("/requests")
    public List<Map<String, Object>> requests(@AuthenticationPrincipal Actor me) {
        return commands.myPinRequests(me.patientId());
    }

    @PostMapping("/requests/{id}/pin")
    public void submitPin(@PathVariable("id") long id, @RequestBody PinCipher body,
                          @AuthenticationPrincipal Actor me) {
        commands.submitWebPin(me.patientId(), id, body == null ? null : body.cipher());
    }

    @PostMapping("/requests/{id}/reject")
    public void rejectPin(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        commands.rejectWebPin(me.patientId(), id);
    }

    @PostMapping("/card/requests")
    public Map<String, Long> createCardRequest(@RequestBody CardSelfRequest body,
                                               @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.createPatientCardRequest(
                me.patientId(), me.id(), body == null ? null : body.kind(), body == null ? 0 : body.stationId()));
    }

    @GetMapping("/card/requests/{id}")
    public Map<String, Object> cardRequestStatus(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return commands.patientCardRequestStatus(me.patientId(), id);
    }
}
