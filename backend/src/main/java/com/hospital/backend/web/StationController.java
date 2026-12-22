package com.hospital.backend.web;

import com.hospital.backend.card.StationService;
import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.ClaimRequest;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.FailRequest;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.SyncRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/station")
public class StationController {
    private static final String KEY = "X-Station-Key";

    private final StationService service;
    private final StationAuth auth;

    public StationController(StationService service, StationAuth auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping("/commands/next")
    public ResponseEntity<Command> next(@RequestHeader(value = KEY, required = false) String key) {
        Command c = service.next(auth.require(key));
        return c == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(c);
    }

    @PostMapping("/challenge")
    public Challenge challenge(@RequestHeader(value = KEY, required = false) String key) {
        return service.challenge(auth.require(key));
    }

    @PostMapping("/commands/{id}/claim")
    public Claim claim(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id,
                       @RequestBody ClaimRequest r) {
        return service.claim(auth.require(key), id, r == null ? null : r.proof());
    }

    @PostMapping("/commands/{id}/complete")
    public CompleteResult complete(@RequestHeader(value = KEY, required = false) String key,
                                   @PathVariable("id") long id, @RequestBody CompleteRequest r) {
        return service.complete(auth.require(key), id, r);
    }

    @PostMapping("/commands/{id}/fail")
    public void fail(@RequestHeader(value = KEY, required = false) String key, @PathVariable("id") long id,
                     @RequestBody FailRequest r) {
        service.fail(auth.require(key), id, r == null ? "" : r.reason());
    }

    @PostMapping("/sync")
    public void sync(@RequestHeader(value = KEY, required = false) String key, @RequestBody SyncRequest r) {
        service.sync(auth.require(key), r);
    }

    @PostMapping("/commands/{id}/pin-request")
    public void pinRequest(@RequestHeader(value = KEY, required = false) String key,
                           @PathVariable("id") long id, @RequestBody PinRequest r) {
        service.pinRequest(auth.require(key), id, r);
    }

    @GetMapping("/commands/{id}/pin")
    public PinReply pinPoll(@RequestHeader(value = KEY, required = false) String key,
                            @PathVariable("id") long id) {
        return service.pinPoll(auth.require(key), id);
    }

    @PostMapping("/commands/{id}/pin-local")
    public void pinLocal(@RequestHeader(value = KEY, required = false) String key,
                         @PathVariable("id") long id) {
        service.pinLocal(auth.require(key), id);
    }
}
