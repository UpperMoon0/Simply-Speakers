# CI and releases

CI runs in the central NsTut-CICD Jenkins shared library, with a pinned
main pipeline and a separate owner PR pipeline. The source repository's verification and artifact tools remain
the test and build contract. External fork PRs are not admitted to private
workers. Native tests and artifacts are recorded by the central Jenkins
artifact/status broker.

A release requires an exact successful main matrix, ten verified JARs,
provenance and a new version. CurseForge and GitHub publication are handled
by the protected central host. No publisher credentials live in this
repository or on build workers. Legacy Actions uploads are not replayed
automatically; reconcile uncertain provider state before a recovery request.

The requested-generation build checks the immutable OpenUI and PacketWeave source locks. The consent-gated Forge 1.12.2 runtime must use the canonical production JARs matching those versions, not a hardcoded or cached older JAR. See [central worker fix](https://github.com/UpperMoon0/NsTut-CICD/pull/1126).

[OpenUI MC 0.0.20](https://github.com/UpperMoon0/OpenUI-MC/releases/tag/v0.0.20)
was published on December 3, 2026 with ten loader artifacts. The build still
verifies each artifact against the dependency lock. The OpenUI release does
not establish that Simply Speakers has passed its own release checks.

## Owner PR graphics checks

Ten compatibility targets use Linux, Xvfb and Mesa llvmpipe under the
software-rendering configuration. The main release matrix still uses native
graphics. Software results cannot establish hardware performance.

The companion CI change adds a single Windows GPU stage to full owner PRs.
It runs `tools/zone_ci.py` against Fabric 1.20.1 with the staged OpenUI and
PacketWeave libraries. The stage checks a clean candidate against the original
particle implementation in both run orders, then runs Iris with shaders off and
Complementary Reimagined active. Each client must report a hardware renderer.
The controller checks the six logs, 28 captures and 26 timing files against the
source and baseline revisions. A partial audit cannot satisfy this stage.

The Fabric 1.20.1 comparison cannot exercise Sable's 1.21.1 physics runtime.
The adapter tests cover moving and rotating poses through a simulated companion.
A visual check on a moving Sable body requires a separate 1.21.1 game session.
