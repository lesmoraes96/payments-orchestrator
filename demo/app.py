"""Interactive demo: what happens to a payment when the processor misbehaves."""
import pandas as pd
import streamlit as st

from simulator import IdempotencyConflict, Settings, Simulator

st.set_page_config(page_title="Payments resilience demo", page_icon="💳", layout="wide")

if "sim" not in st.session_state:
    st.session_state.sim = Simulator()
    st.session_state.counter = 0
    st.session_state.last_key = None
    st.session_state.message = ""

sim: Simulator = st.session_state.sim


def new_key() -> str:
    st.session_state.counter += 1
    return f"order-{st.session_state.counter:03d}"


st.title("Payments resilience demo")
st.caption(
    "A small model of [payments-orchestrator](https://github.com/lesmoraes96/payments-orchestrator). "
    "Break the processor and watch what the service does. Simulated data only."
)

with st.sidebar:
    st.header("Processor behaviour")
    failure = st.slider("Error before charging", 0, 100, 0, help="Percent of calls that fail without charging.")
    drop = st.slider("Response lost after charging", 0, 100, 0,
                     help="The processor charges, but the answer never arrives. This creates ghost charges.")
    down = st.checkbox("Processor down")
    attempts = st.slider("Retry attempts", 1, 5, 3)
    sim.settings = Settings(failure_rate=failure / 100, drop_response_rate=drop / 100,
                            down=down, max_attempts=attempts)
    st.divider()
    if st.button("Reset everything"):
        for k in ("sim", "counter", "last_key", "message"):
            st.session_state.pop(k, None)
        st.rerun()

c1, c2, c3, c4 = st.columns(4)
if c1.button("Send a payment", use_container_width=True):
    key = new_key()
    st.session_state.last_key = key
    p, _ = sim.create_payment(key, 12_500)
    st.session_state.message = f"{p.id}: {p.status}" + (f" ({p.failure_reason})" if p.failure_reason else "")
if c2.button("Send 10 payments", use_container_width=True):
    for _ in range(10):
        key = new_key()
        st.session_state.last_key = key
        sim.create_payment(key, 12_500)
    st.session_state.message = "Sent 10 payments."
if c3.button("Client retries the last request", use_container_width=True,
             help="Same Idempotency-Key and body, as a client would after a timeout."):
    if st.session_state.last_key is None:
        st.session_state.message = "Send a payment first."
    else:
        p, created = sim.create_payment(st.session_state.last_key, 12_500)
        st.session_state.message = (f"Replay: returned {p.id} ({p.status}), nothing charged again."
                                    if not created else f"{p.id}: {p.status}")
if c4.button("Retry with a different amount", use_container_width=True,
             help="Same key, different body: a client bug that must be rejected."):
    if st.session_state.last_key is None:
        st.session_state.message = "Send a payment first."
    else:
        try:
            sim.create_payment(st.session_state.last_key, 99_900)
        except IdempotencyConflict:
            st.session_state.message = "409 Conflict: key already used with a different body."

if st.session_state.message:
    st.info(st.session_state.message)

m1, m2, m3, m4 = st.columns(4)
m1.metric("Circuit breaker", sim.breaker_state)
m2.metric("Payments in our database", len(sim.payments))
m3.metric("Charges at the processor", len(sim.ledger))
m4.metric("Processor calls", sim.processor_calls)

left, right = st.columns(2)
with left:
    st.subheader("Our database")
    df = pd.DataFrame([{"id": p.id, "key": p.key, "status": p.status, "reason": p.failure_reason or ""}
                       for p in sim.payments.values()])
    st.dataframe(df, use_container_width=True, hide_index=True)
with right:
    st.subheader("Processor ledger")
    ledger = pd.DataFrame([{"reference": r, "state": v["state"], "amount": v["amount_minor"] / 100}
                           for r, v in sim.ledger.items()])
    st.dataframe(ledger, use_container_width=True, hide_index=True)

st.subheader("Reconciliation")
if st.button("Run reconciliation"):
    found = sim.reconcile()
    if found:
        st.warning(f"{len(found)} discrepancies found. Money moved that we do not know about.")
        st.dataframe(pd.DataFrame(found), use_container_width=True, hide_index=True)
    else:
        st.success("No discrepancies: both sides agree.")

with st.expander("Event log"):
    st.code("\n".join(sim.log[-40:]) or "Nothing yet.")

with st.expander("What to try"):
    st.markdown(
        "1. Set **Response lost after charging** to 100 and send a payment. Our database says `FAILED`, "
        "but the ledger holds one charge (retries reused the same reference). Run reconciliation.\n"
        "2. Tick **Processor down** and send 6 payments. The breaker opens and later payments fail fast "
        "without calling the processor. Untick it, send another payment after the open period, and the breaker closes.\n"
        "3. Send a payment, then use **Client retries the last request**: same payment, one charge.\n"
        "4. Use **Retry with a different amount**: the service answers 409."
    )
