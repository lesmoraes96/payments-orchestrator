package com.lesmoraes.payments.api;

import com.lesmoraes.payments.processor.ProcessorStatementPort.ProcessorRecord;
import com.lesmoraes.payments.processor.SimulatedProcessor;
import com.lesmoraes.payments.processor.SimulatorSettings;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;

/** Demo-only controls for the simulated processor. Disable with payments.simulator.enabled=false. */
@RestController
@RequestMapping("/simulator")
@ConditionalOnProperty(name = "payments.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimulatorController {

    private final SimulatedProcessor processor;

    public SimulatorController(SimulatedProcessor processor) {
        this.processor = processor;
    }

    @GetMapping("/settings")
    public SimulatorSettings settings() {
        return processor.settings();
    }

    @PutMapping("/settings")
    public SimulatorSettings configure(@RequestBody SimulatorSettings settings) {
        processor.configure(settings);
        return processor.settings();
    }

    @PostMapping("/reset")
    public SimulatorSettings reset() {
        processor.reset();
        return processor.settings();
    }

    @GetMapping("/statement")
    public Collection<ProcessorRecord> statement() {
        return processor.statement().values();
    }
}
