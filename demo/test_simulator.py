import unittest

from simulator import IdempotencyConflict, Settings, Simulator


class SimulatorTest(unittest.TestCase):
    def test_happy_path_authorizes(self):
        sim = Simulator()
        p, created = sim.create_payment("k1", 1000)
        self.assertTrue(created)
        self.assertEqual(p.status, "AUTHORIZED")

    def test_same_key_replays_without_second_charge(self):
        sim = Simulator()
        first, _ = sim.create_payment("k1", 1000)
        second, created = sim.create_payment("k1", 1000)
        self.assertFalse(created)
        self.assertEqual(first.id, second.id)
        self.assertEqual(len(sim.ledger), 1)

    def test_same_key_different_body_conflicts(self):
        sim = Simulator()
        sim.create_payment("k1", 1000)
        with self.assertRaises(IdempotencyConflict):
            sim.create_payment("k1", 2000)

    def test_666_is_declined(self):
        sim = Simulator()
        p, _ = sim.create_payment("k1", 666)
        self.assertEqual(p.status, "DECLINED")

    def test_processor_down_fails_and_charges_nothing(self):
        sim = Simulator(settings=Settings(down=True))
        p, _ = sim.create_payment("k1", 1000)
        self.assertEqual(p.status, "FAILED")
        self.assertEqual(p.failure_reason, "PROCESSOR_UNAVAILABLE")
        self.assertEqual(sim.ledger, {})

    def test_breaker_opens_and_fails_fast(self):
        sim = Simulator(settings=Settings(down=True))
        for i in range(6):
            sim.create_payment(f"k{i}", 1000)
        self.assertEqual(sim.breaker_state, "OPEN")
        calls = sim.processor_calls
        p, _ = sim.create_payment("late", 1000)
        self.assertEqual(p.failure_reason, "PROCESSOR_CIRCUIT_OPEN")
        self.assertEqual(sim.processor_calls, calls)  # no call reached the processor

    def test_breaker_recovers_after_open_period(self):
        sim = Simulator(settings=Settings(down=True))
        for i in range(6):
            sim.create_payment(f"k{i}", 1000)
        sim.settings.down = False
        sim.clock += 11
        p, _ = sim.create_payment("ok", 1000)
        self.assertEqual(p.status, "AUTHORIZED")
        self.assertEqual(sim.breaker_state, "CLOSED")

    def test_lost_response_creates_ghost_charge_found_by_reconciliation(self):
        sim = Simulator(settings=Settings(drop_response_rate=1.0))
        p, _ = sim.create_payment("k1", 4200)
        self.assertEqual(p.status, "FAILED")
        self.assertEqual(len(sim.ledger), 1)  # retries reused the reference: one charge only
        kinds = [d["type"] for d in sim.reconcile()]
        self.assertIn("LOCAL_NOT_AUTHORIZED_BUT_CHARGED", kinds)

    def test_clean_state_has_no_discrepancies(self):
        sim = Simulator()
        sim.create_payment("k1", 1000)
        self.assertEqual(sim.reconcile(), [])


if __name__ == "__main__":
    unittest.main()
