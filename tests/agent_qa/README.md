# Bounded offline request/confirmation session

From repository root, with JDK 17+ and a local org.json:json:20250517 jar:

    python3 tests/agent_qa/verify_requests.py /path/to/json-20250517.jar

No network, emulator, Home Assistant, real credentials, automobile or SMS. This is an opt-in agent session, not a new CI matrix. It compiles the production provider projections, widget display reducer, per-field HA link, causal proof and command worker. Android storage/HTTP are replaced by test ports; the test also compiles actual JSON-to-presentation methods from RakApiVehicle, rather than recoding their behavior. The simulated connection deterministically delays dispatch and can pause connection setup; cancelling that phase must close it without executing an actuator. The recovery tests cover an original monotonic deadline, repeated route generations, logout/permission loss and rebinding to the same visible device. Native widgets/lifecycle and physical behavior require separate verification.
