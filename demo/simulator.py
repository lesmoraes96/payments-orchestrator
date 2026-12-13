"""Pure-Python model of the payments-orchestrator failure handling.

It mirrors the behaviour of the Java service (idempotency, retry, circuit breaker, state
machine, reconciliation) so the failure modes can be explored interactively. It is a teaching
model, not the service itself. Time is virtual: every action advances the clock by one second.
"""
from __future__ import annotations

import hashlib
import random
from dataclasses import dataclass, field
from typing import Optional

BREAKER_WINDOW = 10
BREAKER_MIN_CALLS = 5
BREAKER_FAILURE_RATE = 0.5
BREAKER_OPEN_SECONDS = 10
MAX_ATTEMPTS = 3

TRANSITIONS = {
    "PENDING": {"AUTHORIZED", "DECLINED", "FAILED"},
    "AUTHORIZED": {"CAPTURED"},
    "CAPTURED": {"REFUNDED"},
}


class ProcessorUnavailable(Exception):
    pass


class CircuitOpen(Exception):
    pass


class IdempotencyConflict(Exception):
    pass


@dataclass
class Settings:
    failure_rate: float = 0.0        # fails before doing any work
    drop_response_rate: float = 0.0  # does the work, then the response is lost
    down: bool = False
    max_attempts: int = MAX_ATTEMPTS


@dataclass
class Payment:
    id: str
    key: str
    request_hash: str
    amount_minor: int
    currency: str
    status: str = "PENDING"
    failure_reason: Optional[str] = None


@dataclass
class Simulator:
    seed: int = 7
    settings: Settings = field(default_factory=Settings)

    def __post_init__(self) -> None:
        self.rng = random.Random(self.seed)
        self.clock = 0
        self.payments: dict[str, Payment] = {}
        self.by_key: dict[str, str] = {}
        self.ledger: dict[str, dict] = {}     # processor side, keyed by reference
        self.outbox: list[dict] = []
        self.log: list[str] = []
        self.breaker_state = "CLOSED"
        self.breaker_opened_at = 0
        self.window: list[bool] = []          # True = failure
        self.processor_calls = 0
        self._next_id = 1

    # ---------- circuit breaker ----------
    def _breaker_allows(self) -> bool:
        if self.breaker_state == "OPEN":
            if self.clock - self.breaker_opened_at >= BREAKER_OPEN_SECONDS:
                self.breaker_state = "HALF_OPEN"
                self.log.append(f"t={self.clock}s breaker HALF_OPEN (probing)")
                return True
            return False
        return True

    def _record(self, failed: bool) -> None:
        if self.breaker_state == "HALF_OPEN":
            if failed:
                self._open()
            else:
                self.breaker_state = "CLOSED"
                self.window.clear()
                self.log.append(f"t={self.clock}s breaker CLOSED")
            return
        self.window.append(failed)
        self.window = self.window[-BREAKER_WINDOW:]
        if len(self.window) >= BREAKER_MIN_CALLS:
            if sum(self.window) / len(self.window) >= BREAKER_FAILURE_RATE:
                self._open()

    def _open(self) -> None:
        self.breaker_state = "OPEN"
        self.breaker_opened_at = self.clock
        self.log.append(f"t={self.clock}s breaker OPEN: new payments fail fast")

    # ---------- processor ----------
    def _processor_authorize(self, reference: str, amount: int, currency: str) -> dict:
        """One attempt. Idempotent on reference, like the real processor port."""
        self.processor_calls += 1
        s = self.settings
        if s.down or self.rng.random() < s.failure_rate:
            raise ProcessorUnavailable("processor error")
        if reference not in self.ledger:
            state = "DECLINED" if amount == 666 else "AUTHORIZED"
            self.ledger[reference] = {"amount_minor": amount, "currency": currency, "state": state}
        if self.rng.random() < s.drop_response_rate:
            raise ProcessorUnavailable("response lost after the charge was made")
        return self.ledger[reference]

    def _authorize_with_resilience(self, p: Payment) -> dict:
        last: Optional[Exception] = None
        for attempt in range(1, self.settings.max_attempts + 1):
            if not self._breaker_allows():
                raise CircuitOpen()
            try:
                result = self._processor_authorize(p.id, p.amount_minor, p.currency)
                self._record(False)
                return result
            except ProcessorUnavailable as e:
                self._record(True)
                last = e
                self.log.append(f"t={self.clock}s attempt {attempt} failed for {p.id}: {e}")
        raise last  # type: ignore[misc]

    # ---------- orchestration ----------
    def _transition(self, p: Payment, nxt: str, reason: Optional[str] = None) -> None:
        if nxt == p.status:
            return
        if nxt not in TRANSITIONS.get(p.status, set()):
            raise ValueError(f"invalid transition {p.status} -> {nxt}")
        p.status = nxt
        p.failure_reason = reason
        self.outbox.append({"payment": p.id, "status": nxt})

    def create_payment(self, key: str, amount_minor: int, currency: str = "EUR") -> tuple[Payment, bool]:
        """Returns (payment, created). created=False means an idempotent replay."""
        self.clock += 1
        h = hashlib.sha256(f"{amount_minor}|{currency}".encode()).hexdigest()
        if key in self.by_key:
            existing = self.payments[self.by_key[key]]
            if existing.request_hash != h:
                raise IdempotencyConflict(key)
            self.log.append(f"t={self.clock}s replay of key {key}: returned {existing.id}, nothing charged")
            return existing, False
        pid = f"pay_{self._next_id:04d}"
        self._next_id += 1
        p = Payment(pid, key, h, amount_minor, currency)
        self.payments[pid] = p
        self.by_key[key] = pid
        try:
            result = self._authorize_with_resilience(p)
            if result["state"] == "AUTHORIZED":
                self._transition(p, "AUTHORIZED")
            else:
                self._transition(p, "DECLINED", "DECLINED_BY_PROCESSOR")
        except CircuitOpen:
            self._transition(p, "FAILED", "PROCESSOR_CIRCUIT_OPEN")
        except ProcessorUnavailable:
            self._transition(p, "FAILED", "PROCESSOR_UNAVAILABLE")
        return p, True

    # ---------- reconciliation ----------
    def reconcile(self) -> list[dict]:
        found: list[dict] = []
        for p in self.payments.values():
            rec = self.ledger.get(p.id)
            if p.status in ("PENDING", "FAILED"):
                if rec and rec["state"] != "DECLINED":
                    found.append({"payment": p.id, "type": "LOCAL_NOT_AUTHORIZED_BUT_CHARGED",
                                  "detail": f"local={p.status}, processor={rec['state']}"})
            else:
                expected = p.status
                if rec is None:
                    found.append({"payment": p.id, "type": "MISSING_AT_PROCESSOR", "detail": f"local={expected}"})
                elif rec["state"] != expected:
                    found.append({"payment": p.id, "type": "STATE_MISMATCH",
                                  "detail": f"local={expected}, processor={rec['state']}"})
        for ref in self.ledger:
            if ref not in self.payments:
                found.append({"payment": ref, "type": "ORPHAN_AT_PROCESSOR", "detail": "unknown payment"})
        return found

    def charged_total(self) -> int:
        return sum(r["amount_minor"] for r in self.ledger.values() if r["state"] == "AUTHORIZED")
