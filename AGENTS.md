# MAT MCP

Independent Kotlin/JVM read-only MCP server; Android project source is not required.

- Current v0.5 exposes exactly five public catalog tools. No keys, ADB, USB, phone, account login or Android settings are needed.
- Main must not register legacy RuntimeTools. Their source/tests are historical references; the Android bridge was removed. Do not direct users to Settings → AI connections or invent a key-creation flow.
- Personal account/ledger reads and hosted sign-in are not implemented; describe this clearly. Remote public catalog access is implemented; future private account access needs a separate backend/OAuth/sync design.
- Java 17+, official Kotlin MCP SDK. Versions in gradle/libs.versions.toml. Build: ./gradlew test installDist distZip sourceZip.
- Keep stdout exclusively MCP; logs stderr. Preserve argument validation, pagination, HTTPS allowlist, timeouts/body limits and resolvedReminders-only projection.
- Catalog profiles are references, not personal due status or future costs. No private files, credentials, SQL or writes.
- Update Main/build version, README/examples and capabilities together. Binary ZIP contains only current capability guidance, not historical phone setup.
- Test real stdio inventory without any connection-key environment variable. Test extracted ZIP from an unrelated path with spaces.
- No machine-specific/private paths, keys, APKs, source or caches in binary distributions. Do not publish or edit user app configuration unless requested.

- Default launch remains stdio. `--http` serves stateless Streamable HTTP at `/mcp` and health at `/health` using the official SDK; no local installation is needed by remote clients.
- Render deployment must use `plan: free`, Docker, Java 17, non-root runtime, PORT and RENDER_EXTERNAL_HOSTNAME. The user selected the public SamyakTechLabs/mat_mcp_android repository; keep credentials and private data out of source. Never claim deployment or a hostname until verified live.
- Preserve the 64 KiB inbound body bound, 16 active POST limit, SDK Host/Origin validation, independent clients and HTTP/stdio tests. No personal auth, SSE stream or database is added.
- Docker context and GitHub must exclude secrets, caches, build output and machine paths. Configure trusted custom domains/origins explicitly; do not disable host protection.

- CI container health checks must retry connection resets as well as refused connections while the JVM starts; bound connection, request and total retry time, and retain container logs on failure.
