package com.lesmoraes.payments.processor;

/**
 * Failure knobs of the simulated processor.
 *
 * @param latencyMs        artificial latency added to every call
 * @param failureRate      probability (0..1) that a call fails before the processor does any work
 * @param dropResponseRate probability (0..1) that the processor does the work but the response is lost
 * @param down             when true every call fails immediately
 */
public record SimulatorSettings(long latencyMs, double failureRate, double dropResponseRate, boolean down) {

    public static SimulatorSettings healthy() {
        return new SimulatorSettings(0, 0, 0, false);
    }
}
