package com.hospital.backend.web;

import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import com.hospital.backend.visit.VisitService;
import com.hospital.contract.CardProfile;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/doctor")
public class DoctorController {
    private final VisitService visits;
    private final ViewService views;

    public DoctorController(VisitService visits, ViewService views) {
        this.visits = visits;
        this.views = views;
    }

    @GetMapping("/waiting")
    public List<Map<String, Object>> waiting() {
        return views.waiting();
    }

    @GetMapping("/medicines")
    public List<Map<String, Object>> medicines() {
        return views.medicines();
    }

    @GetMapping("/visits/{id}")
    public CardProfile open(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return visits.openForDoctor(id, me.username());
    }

    @GetMapping("/visits/{id}/draft")
    public Map<String, Object> getDraft(@PathVariable("id") long id) {
        return visits.loadDraft(id);
    }

    @PutMapping("/visits/{id}/draft")
    public Map<String, Object> saveDraft(@PathVariable("id") long id, @RequestBody VisitService.Exam draft,
                                         @AuthenticationPrincipal Actor me) {
        return visits.saveDraft(id, draft, me.id(), me.username());
    }

    @GetMapping("/visits/{id}/previous")
    public List<Map<String, Object>> previousVisits(@PathVariable("id") long id) {
        return views.previousVisitsForVisit(id);
    }

    @GetMapping("/history")
    public List<Map<String, Object>> history(
            @RequestParam(value = "q", defaultValue = "") String q,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal Actor me) {
        return views.doctorHistory(me.id(), q, from, to);
    }

    @PostMapping("/visits/{id}/finish")
    public Map<String, String> finish(@PathVariable("id") long id, @RequestBody VisitService.Exam exam,
                                      @AuthenticationPrincipal Actor me) {
        return Map.of("invoiceCode", visits.finish(id, exam, me.id(), me.username()));
    }
}
