# MAT MCP

Standalone read-only MCP server for MAT's public vehicle catalog. Version **0.5.0**
exposes five catalog tools and requires **no connection key, MAT account, phone, ADB
or USB connection**. The AI is supplied by your chosen MCP client.

## What works now

- Public vehicle years, makes, models and detailed variants.
- Manufacturer maintenance profile references from API `services.resolvedReminders`.
- Explicit pagination and bounded read-only HTTPS requests.

**Personal account access is not implemented.** This version cannot read saved
vehicles, personal fuel/expense/service history, reminders or calculate personal due
maintenance/upcoming costs. The Android integration prototype was removed at the
user's request. There is currently no Settings → AI connections screen or working
MAT key-generation flow to configure. Personal sign-in would need backend authorization, authenticated data reads and reliable ledger sync.
The remote connection below exposes only the public catalog.
Do not follow older v0.3 ZIP/readme instructions for the removed phone bridge.

## Connect by URL (no local installation)

This version supports anonymous remote MCP using Streamable HTTP. Once deployed,
add the actual `https://YOUR-SERVICE.onrender.com/mcp` URL to a client that supports
remote Streamable HTTP MCP. No MAT token, Java, phone or local script is required
on users' computers. The GitHub repository can remain private.

Codex example (replace the hostname with the actual deployed service):

```toml
[mcp_servers.mat]
url = "https://YOUR-SERVICE.onrender.com/mcp"
startup_timeout_sec = 120
tool_timeout_sec = 60
```

Other clients: use their remote MCP server setup and enter that same `/mcp` URL,
with authentication disabled. Client support and account requirements vary.
Do not place a URL in a local `command` field.

### Deploy on Render Free

1. Push this source to GitHub, excluding caches and secrets. The current repository is public: https://github.com/SamyakTechLabs/mat_mcp_android.
2. In Render, connect GitHub and grant access to this repository.
3. Create a Blueprint from `render.yaml`, or a Web Service with Docker runtime,
   the **Free** instance plan, and health check `/health`.
4. After deployment succeeds, copy Render's actual HTTPS service URL and append
   `/mcp`. Check `/health`, then initialize/list/call using a remote MCP client.

The hostname in the examples is a placeholder, not a deployed service.
Render supplies `PORT` and `RENDER_EXTERNAL_HOSTNAME` automatically. HTTPS
terminates at Render; the container binds HTTP to `0.0.0.0:$PORT` internally.
There is no database, persistent disk or paid service in the deployment blueprint.
Render needs repository access to build the source; users of the MCP URL
receive only tool results, not access to the repository.

Render Free currently sleeps after 15 minutes without inbound traffic and may
need about a minute to wake. An MCP connection can time out on the first attempt;
wait and retry. Free usage limits apply; this is suitable for an initial public
preview rather than an always-available service. See https://render.com/docs/free.
No keep-alive service is configured.

### Run and verify HTTP locally (maintainers only)

```sh
./gradlew test installDist
./build/install/mat-mcp/bin/mat-mcp --http
# Default HTTP port: 8080. GET /health returns ok; MCP POST endpoint: /mcp.
```

Docker: `docker build -t mat-mcp .`, then
`docker run --rm -p 8080:8080 mat-mcp`. The runtime image includes Java 17 and runs
as a non-root user. The default launch mode outside Docker remains stdio.

HTTP requests are stateless with JSON responses and no idle session storage.
The endpoint uses the official SDK transport, allows at most 16 active POSTs,
and limits each incoming body to 64 KiB. Busy requests receive HTTP 503 and
`Retry-After: 5`. Existing upstream timeouts, response bounds and validation apply.
GET/DELETE on `/mcp` return 405; this server offers no SSE notification stream.
Host/Origin validation permits localhost and the exact Render hostname.
Non-browser clients may omit Origin. For custom domains add comma-separated
hostnames via `MAT_MCP_ALLOWED_HOSTS`; for a trusted browser integration add full
origins via `MAT_MCP_ALLOWED_ORIGINS`. CORS is not enabled by default.
`MAT_MCP_HOST` overrides the bind address for local testing; `PORT` must be 1–65535.

## Connect Claude Desktop on this Mac

The project is already built locally. In Claude Desktop, open Settings → Developer →
Edit Config. Merge this entry into claude_desktop_config.json, preserving other
servers and preferences:

```json
{
  "mcpServers": {
    "mat": {
      "command": "/bin/sh",
      "args": ["/absolute/path/to/MAT_MCP/run.sh"]
    }
  }
}
```

Replace the path with your actual project folder. Do not add MAT_MCP_CONNECTION_KEY.
A Claude/Anthropic API key is not used by this server. Fully quit and reopen Claude
after updating the installed server so cached tools from v0.3 disappear.

Try: **“Use MAT to list available vehicle years.”**
Then: **“Find the 2024 Maruti Suzuki Swift variants using MAT.”**

## Install the portable ZIP

Extract `mat-mcp-0.5.0.zip`, install Java 17 or newer, and point your MCP client to
`/absolute/path/to/mat-mcp-0.5.0/bin/mat-mcp`. The archive contains launchers,
required Java libraries and current setup examples; Gradle/Android source are not
needed to run it. Java is not bundled. Windows also has a `.bat` launcher, requiring
client/platform-specific setup and validation.

Claude example:

```json
{
  "mcpServers": {
    "mat": {
      "command": "/absolute/path/to/mat-mcp-0.5.0/bin/mat-mcp"
    }
  }
}
```

Codex example:

```sh
codex mcp add mat -- /absolute/path/to/mat-mcp-0.5.0/bin/mat-mcp
```

If your desktop client cannot find Java, set JAVA_HOME in its server environment.
The development run.sh also checks Android Studio's bundled Java as an optional
fallback on macOS; Android Studio itself is not required.

## Tools

| Tool | Required inputs |
|---|---|
| `mat_list_years` | None |
| `mat_list_makes` | `year` |
| `mat_list_models` | `year`, `makeId` |
| `mat_list_variants` | `year`, `makeId`, `modelId` |
| `mat_get_maintenance_profiles` | `year`, `makeId`, `modelId` |

All tools accept integer page (default 1) and limit (default 20, maximum 100).
Inspect hasMore and request subsequent pages explicitly. Use catalog IDs from
preceding queries. Catalog schedules are not a personal vehicle's confirmed status.

Requests use https://dev.myautotracker.app/api/vehicles/, need internet access,
reject redirects, have a 20-second total deadline and a 2 MiB body limit. Errors
omit upstream bodies. Stdout is reserved for MCP; logs go to stderr.

## Build and package

```sh
./gradlew test installDist distZip sourceZip
```

Run `./run.sh` after building. Dependency versions live in gradle/libs.versions.toml.
The legacy RuntimeTools/RuntimeTransport prototype and tests are retained as source
reference only; Main does not register or instantiate runtime tools. Historical
protocol docs are not current setup instructions and are excluded from the binary
ZIP. Do not enable obsolete runtime tools without a separately implemented,
verified data source and authorization design.

GitHub CI builds and starts the Docker image. Its health probe retries transient
connection resets/refusals during JVM startup with bounded timeouts; container logs
are retained in the workflow output if startup fails.
