package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.card.CommandService;
import com.hospital.backend.patient.PatientService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import com.hospital.backend.visit.VisitService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Màn hình của nhân viên y tế. Mọi đường dẫn /api/staff/** chỉ vai trò STAFF vào được. */
@RestController
@RequestMapping("/api/staff")
public class StaffController {
    public record Visit(String patientCode, String reason) {
    }

    public record Money(String patientCode, int amount, long stationId) {
    }

    public record AtStation(String code, long stationId) {
    }

    private final PatientService patients;
    private final AccountService accounts;
    private final VisitService visits;
    private final CommandService commands;
    private final ViewService views;

    public StaffController(PatientService patients, AccountService accounts, VisitService visits,
                           CommandService commands, ViewService views) {
        this.patients = patients;
        this.accounts = accounts;
        this.visits = visits;
        this.commands = commands;
        this.views = views;
    }

    @Transactional
    @PostMapping("/patients")
    public Map<String, String> create(@RequestBody PatientService.Input in, @AuthenticationPrincipal Actor me) {
        String code = patients.create(in, me.username());
        return Map.of("code", code, "tempPassword", accounts.createForPatient(code, me.username()));
    }

    @PutMapping("/patients/{code}")
    public void update(@PathVariable("code") String code, @RequestBody PatientService.Input in,
                       @AuthenticationPrincipal Actor me) {
        patients.update(code, in, me.username());
    }

    @PostMapping("/check-in")
    public Map<String, Long> checkIn(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.checkIn(r.stationId(), me.id()));
    }

    @PostMapping("/visits")
    public Map<String, Long> visit(@RequestBody Visit r, @AuthenticationPrincipal Actor me) {
        return Map.of("id", visits.open(r.patientCode(), r.reason(), me.username()));
    }

    @GetMapping("/visits/recent")
    public List<Map<String, Object>> recentVisits() {
        return views.recentVisits();
    }

    @GetMapping("/invoices")
    public List<Map<String, Object>> invoices() {
        return views.unpaidInvoices();
    }

    @GetMapping("/invoices/search")
    public Map<String, Object> searchInvoices(
            @RequestParam(value = "tab", defaultValue = "unpaid") String tab,
            @RequestParam(value = "q", defaultValue = "") String q,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "method", required = false) String method,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return views.searchInvoices(tab, q, status, method, from, to);
    }

    @GetMapping("/invoices/{code}")
    public Map<String, Object> invoiceDetail(@PathVariable("code") String code) {
        return views.invoiceDetail(code);
    }

    @PostMapping("/topup")
    public Map<String, Long> topup(@RequestBody Money r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.topup(r.patientCode(), r.amount(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/refund")
    public Map<String, Long> refund(@RequestBody Money r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.refund(r.patientCode(), r.amount(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/transfer")
    public Map<String, Long> transfer(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.transfer(r.code(), r.stationId(), me.id(), me.username()));
    }

    @PostMapping("/pay-card")
    public Map<String, Long> payCard(@RequestBody AtStation r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.pay(r.code(), r.stationId(), me.id()));
    }

    @PostMapping("/pay-cash/{code}")
    public void payCash(@PathVariable("code") String code, @AuthenticationPrincipal Actor me) {
        commands.payCash(code, me.username());
    }

    @PostMapping("/commands/{id}/resend")
    public Map<String, Long> resend(@PathVariable("id") long id, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.resend(id, me.id()));
    }

    @PostMapping("/patients/{code}/password")
    public Map<String, String> resetPassword(@PathVariable("code") String code, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.resetPassword(code, true, me.username()));
    }
}
