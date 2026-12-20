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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Phần dùng chung của ADMIN và STAFF. */
@RestController
@RequestMapping("/api/desk")
public class DeskController {
    private final ViewService views;
    private final PatientService patients;
    private final CommandService commands;

    public DeskController(ViewService views, PatientService patients, CommandService commands) {
        this.views = views;
        this.patients = patients;
        this.commands = commands;
    }

    @GetMapping("/patients")
    public List<Map<String, Object>> search(@RequestParam(value = "q", defaultValue = "") String q) {
        return views.patients(q);
    }

    /** Chỉ phần hành chính. Dị ứng, bệnh nền không trả ra ở đây. */
    @GetMapping("/patients/{code}")
    public PatientService.Input patient(@PathVariable("code") String code) {
        CardProfile p = patients.profile(code);
        return new PatientService.Input(p.fullName(), p.birthDate(), p.gender(), p.hometown(),
                p.insuranceNo(), p.phone(), p.address(), p.bloodType(), p.photo());
    }

    @PostMapping("/cards/{patientCode}/lock")
    public void lock(@PathVariable("patientCode") String code, @AuthenticationPrincipal Actor me) {
        commands.setLocked(code, true, me.username());
    }

    @GetMapping("/commands/{id}")
    public CommandService.Status command(@PathVariable("id") long id) {
        return commands.status(id);
    }

    @GetMapping("/stations")
    public List<Map<String, Object>> stations() {
        return views.stations();
    }
}
