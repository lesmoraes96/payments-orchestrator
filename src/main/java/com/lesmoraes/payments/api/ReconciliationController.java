package com.lesmoraes.payments.api;

import com.lesmoraes.payments.reconciliation.ReconciliationReport;
import com.lesmoraes.payments.reconciliation.ReconciliationService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/reconciliation")
public class ReconciliationController {

    private final ReconciliationService service;

    public ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @PostMapping("/run")
    public ReconciliationReport run(@RequestParam(defaultValue = "60") long graceSeconds) {
        return service.run(graceSeconds);
    }
}
