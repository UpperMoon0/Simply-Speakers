# CI and releases

CI runs in the central NsTut-CICD Jenkins shared library, via the two-line
Jenkinsfile. The source repository's verification and artifact tools remain
the test and build contract. External fork PRs are not admitted to private
workers. Native tests and artifacts are recorded by the central Jenkins
artifact/status broker.

A release requires an exact successful main matrix, ten verified JARs,
provenance and a new version. CurseForge and GitHub publication are handled
by the protected central host. No publisher credentials live in this
repository or on build workers. Legacy Actions uploads are not replayed
automatically; reconcile uncertain provider state before a recovery request.

The requested-generation build checks the immutable OpenUI and PacketWeave source locks. The consent-gated Forge 1.12.2 runtime must use the canonical production JARs matching those versions, not a hardcoded or cached older JAR. See [central worker fix](https://github.com/UpperMoon0/NsTut-CICD/pull/1126). OpenUI 0.0.20 loader artifacts must be verified and published before a dependent public release.
