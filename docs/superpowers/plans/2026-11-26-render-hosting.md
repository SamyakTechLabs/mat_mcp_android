# Render Hosting Implementation Plan

> Execute inline in this session, using test-first implementation and verification before publishing.

**Goal:** Publish MAT_MCP to a private GitHub repository and expose its five public catalog tools using a Render Free HTTPS endpoint.
**Architecture:** Preserve default stdio mode. Add an explicit --http mode using the official Kotlin MCP SDK and Ktor, stateless JSON responses at /mcp, health check at /health. Package Java 17 in Docker; Render supplies PORT and HTTPS.
**Tech Stack:** Existing Kotlin/JVM and MCP SDK 0.16.0; compatible Ktor 3.5.2; Docker; Render Free.
**Spec:** User approved Render Free, private GitHub, anonymous public URL. No personal-account features.

## Constraints and review focus
- Exactly five catalog tools; no runtime/ADB registration or account data.
- Preserve stdio clean output and EOF shutdown.
- Bound incoming bodies and simultaneous requests; validate browser origins.
- Free hosting sleeps: document reconnect/retry; no availability promise.
- Never include credentials, caches, host paths or build products in GitHub/Docker context.

## Tasks
- [x] Add process-level failing HTTP tests: health, initialize, tools/list, validation errors, multiple clients, origin/body limits, missing routes.
- [x] Extract shared server factory; implement --http with official stateless transport; run tests through real HTTP.
- [x] Add Dockerfile, .dockerignore, render.yaml (plan: free), CI and URL client examples; update README, capabilities and agent guidance to v0.5.0.
- [x] Run full test/package suite and portable launcher from a path with spaces; inspect source and ZIP content for private material.
- [ ] Copy reviewed changes to MAT_MCP, create private repository, upload sources, deploy Render Free and verify live initialize/tools/list/tool call.

## Execution record
- Existing MAT_MCP has an unborn main branch and no remote. Work in an isolated temporary copy rather than altering the original before verification.
- GitHub connector can read/write existing repositories but cannot create repositories. Browser currently requires GitHub sign-in. Render connection has been requested; implementation can proceed independently.

- Verification: 28 tests passed; test/installDist/distZip/sourceZip succeeded. Extracted ZIP initialized/listed five tools and shut down on EOF from an unrelated path with spaces. HTTP initialized, accepted exact Render hostname, rejected hostile Host and completed a real public mat_list_years call. No Docker engine is installed locally; CI includes Docker build/start/health checks, pending GitHub upload.
- Independent review found no blocking defects. GitHub sign-in and Render account connection remain pending; no repository or deployment has been created.

- User update: publish to the public SamyakTechLabs/mat_mcp_android repository. This supersedes the original private-repository requirement.
