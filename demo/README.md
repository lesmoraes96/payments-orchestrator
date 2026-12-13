# Payments resilience demo

An interactive Streamlit model of how [payments-orchestrator](../README.md) behaves when the payment processor fails. Simulated data only.

The logic lives in `simulator.py` (plain Python, unit-tested). `app.py` is a thin UI over it. This is a teaching model of the Java service, not the service itself: the real behaviour, with PostgreSQL and Kafka, is covered by the Java integration tests.

```bash
pip install -r requirements.txt
python -m unittest -q          # tests
streamlit run app.py
```
