# Independent project extraction

User request (2026-11-25): distribute MAT MCP independently of the Android source
project so users can connect a compatible MAT app to Codex or Claude.

Selected approach: independent Kotlin/JVM project, with its own wrapper/catalog and
a prebuilt ZIP containing launchers and Java libraries. A hosted service is unnecessary
for this local ADB workflow. Keep the installed debug-app bridge and all 12 tool
implementations unchanged. Do not enable release access or publish to an external
registry/account. No Android app data or code enters the distribution.

Verification: run all existing tests and build installDist/distZip in the independent
project. Extract the ZIP into a path with spaces outside both repositories and run
initialize, tools/list, runtime device/status/garage reads. Inspect archive contents
and confirm the server no longer depends on Android root files. Update the existing
Codex connection only after that succeeds; remove the superseded embedded sources
and their unused Android version-catalog entries, retaining the Android debug bridge.

## Superseding protocol-v2 update (2026-11-25)

The original extraction constraints above describe version 0.2.0. Version 0.3.0
supersedes the debug-only restriction: compatible release apps provide explicit
Settings → AI connections consent and a per-installation connection key. The MCP
requires MAT_MCP_CONNECTION_KEY for app reads, without exposing it to the AI client
as a tool argument. Catalog/discovery remain independent. Packaging and source-free
installation do not publish the required Android update to Google Play. See the
current README and RUNTIME_PROTOCOL.md for setup and the binding wire contract.
