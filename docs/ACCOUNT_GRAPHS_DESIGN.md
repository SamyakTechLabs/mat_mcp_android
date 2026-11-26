# MAT account graphs: implementation design

Status: superseded by the device-local requirement below; no account connection or graphs have been implemented. The cloud-API proposal retained below is research only, not the selected approach.
Date: 2026-11-26
Owner project: MAT_MCP. No Android changes or Android source dependency.

## Updated requirement: phone-local data

The user clarified that fuel/vehicle/expense data must come from the device,
without depending on the MAT backend ledger. Firebase Authentication settings
are accessible. Firebase sign-in verifies identity; it does not grant access to
an installed Android app's private Room database.

The standalone MAT_MCP project must remain separate. The app currently has no
MCP bridge (it was removed at the user's request). Therefore live device data
requires an explicitly authorized opt-in app-side feature or an existing export.
No Android change is authorized by this document, and no Android files were
changed for this investigation.

Two feasible directions need a user choice:

- Live data: a small app-side read-only integration with per-user consent. For
  remote access without ADB/USB, the phone sends selected data through an
  authenticated HTTPS relay or sync service. Firebase can supply identity and,
  if selected, relay infrastructure. This is still infrastructure, even though
  it is independent of the existing MAT backend. The MCP source stays separate;
  the phone must contain the consent/export integration. Updates are only as
  fresh as the phone's connectivity and Android background execution allow.
- No Android changes: import a user-selected supported export/backup into the
  standalone MCP. This is a snapshot. Firebase sign-in alone cannot turn it into
  live access. Backup format, encryption and explicit file-access consent must
  be resolved before implementation; no private backup was opened here.

Do not implement the cloud-ledger proposal below as if it satisfies this update.

## Requested result

A user connects MAT to an MCP client, signs in with the same MAT account,
consents to read-only access, and asks for fuel, mileage or expense graphs.
No USB, ADB, debug APK, connection key or project source is required by the user.

## Architecture

Use a hosted HTTP MCP service in this independent project, with a browser
sign-in/consent flow backed by MAT's existing Firebase phone authentication.
Use a maintained OAuth authorization-server implementation rather than inventing
a token protocol. Local stdio catalog tools remain available during development.
Host/provider selection is still required; no server has been deployed.

The connection flow is:

1. MCP client discovers the protected resource and authorization server.
2. Browser opens MAT sign-in. Firebase verifies the phone number with OTP and
   the required web reCAPTCHA. The OTP and Firebase token never enter chat.
3. The server exchanges the verified Firebase ID token through MAT login.
4. Show the requesting client and the requested read-only permissions. A
   denial returns no records. Authorization uses code flow with S256 PKCE,
   exact registered redirect URIs, state and resource/audience binding.
5. Issue an MCP-specific token. Store any upstream MAT refresh token encrypted,
   bound to this user's grant. Never pass MAT tokens through as MCP tokens.
6. For each graph call, validate the grant, fetch this user's vehicle and
   complete paginated ledger, calculate and return chart data plus an image.
7. Disconnect revokes the grant and removes stored upstream credentials.

Other approaches: local browser login plus stdio is useful for a developer
pilot but still requires a local installation; it does not meet the normal-user
remote connection goal. An Android runtime bridge contradicts the requested
account-login flow and is excluded.

## Verified API contract

Read public production documentation at
https://api.myautotracker.app/openapi.json on 2026-11-26. Development documentation
at https://api.dev.myautotracker.app/openapi.json describes the same routes.
No personal records, account credentials or development token helpers were used.

| Purpose | Endpoint | Documented contract |
| --- | --- | --- |
| MAT login | POST /api/v2/auth/login | Firebase id_token; returns access_token, refresh_token, expires_in |
| Refresh MAT session | POST /api/v2/auth/refresh | refresh_token |
| Identify session | GET /api/v2/auth/me | Bearer auth; user_id and profile |
| List user's vehicles | GET /api/v2/vehicles | Bearer auth; page and page_size |
| Read selected vehicle | GET /api/v2/vehicles/{vehicle_id} | Bearer auth; vehicle metadata and units |
| Fuel history | GET /api/v2/vehicles/{vehicle_id}/fuel | Bearer auth; page and page_size |
| Expense history | GET /api/v2/vehicles/{vehicle_id}/expenses | Bearer auth; page and page_size |

PaginatedResponse contains items, total, page, page_size, total_pages. page_size
is at most 100. Fetch every page needed for a report, validate ownership on every
request, deduplicate IDs and reject changing/inconsistent page snapshots rather
than silently describing an incomplete report as complete. Define a bounded
report size and return an explicit limit error if exceeded. The APIs do not
currently document a snapshot cursor or authoritative phone sync watermark.

FuelResponse includes fuel_id, vehicle_id, quantity, quantity_volume, total_cost,
date, nullable odometer_reading, odometer_type, is_full_tank and currency_code.
ExpenseResponse includes expense_id, vehicle_id, expense_type, amount, date,
nullable odometer_reading and currency_code. Only project the fields needed for
the report; omit receipts, notes, addresses and other unrelated private fields.

Production API root /.well-known/oauth-authorization-server and
/.well-known/openid-configuration returned 404. No OAuth routes appear in the
published schema. This is evidence about these locations, not proof that no
separate MAT authorization service exists.

## Proposed tools and graph output

- mat_list_my_vehicles: minimal vehicle ID, label and supported units.
- mat_get_fuel_graph: monthly fuel usage and fuel spend; explicitly distinguish
  interval allocation from purchase-date totals.
- mat_get_mileage_graph: distance travelled and full-tank fuel-efficiency
  observations; missing readings remain gaps.
- mat_get_expense_graph: monthly ownership expenses with category breakdown.

Arguments contain vehicle ID, date range, time zone and supported display units,
never an account ID, credential, arbitrary upstream URL or arbitrary API path.
Use strict schema validation and report only the signed-in user's records.

Every response includes structured series, units/currency, period boundaries,
calculation method, fetchedAt, excluded-record counts and coverage warnings.
Return an MCP image for clients supporting image results and the same structured
series as a fallback. An embedded interactive MCP App is optional follow-up,
not a prerequisite for usable graphs. The exact host rendering must be tested.

## Calculation rules

- Use timestamp-aware date parsing and the requested time zone for month buckets.
- Normalize only recognized units: canonical km and litres, with explicit
  US/Imperial gallon distinctions. Keep mass/electrical quantities separate.
- Match MAT's monthly analytics convention: allocate a fuel fill over the
  preceding actual dated interval. Same-day fills stay on that date. Do not
  fabricate a preceding odometer or tracking date. Show exclusions when an
  interval cannot be established. Expense entries belong to their entry date.
- Fuel efficiency uses two known full-tank observations: distance between their
  actual odometers divided by all fuel added after the preceding full fill,
  including partial fills and the closing full fill. The first full tank and
  trailing partial fills do not establish an efficiency observation.
- Sort deterministically; reset an efficiency interval after missing/invalid
  readings, ambiguous ordering or an odometer rollback. Never infer distance.
- Monetary arithmetic uses decimal values. Do not combine mixed or unknown
  currencies; monetary reports are unavailable for that vehicle until resolved,
  while valid nonmonetary series may remain available. Never use current FX
  conversion without an explicitly designed exchange-rate policy.
- An empty cloud history means no server records returned, not zero lifetime
  expenditure. Do not imply that a graph includes unsynced phone-only data.
- Preserve Android analytics subscription/code-trial protection. The published
  UserProfile schema has no entitlement field, so the backend must supply an
  authoritative entitlement decision before protected reports are exposed.

## Security and failure behavior

Read-only allowlisted ledger GETs only; login/refresh/revocation are the only
session mutations. TLS, no upstream redirects, bounded streaming bodies,
timeouts, bounded pagination, per-user rate limits and safe error messages.
Keep credentials out of logs, tool inputs, tool results, model context and ZIPs.
Validate tenant ownership, expiry, issuer, audience, scope and revocation on each
request. A guessed vehicle ID must never cross account boundaries. Hosted MCP
sessions, caches and report artifacts must be bound to the authenticated user.

An expired/revoked login requests reconnection. No account yields no personal
tools result. Unsupported/missing units, currency or insufficient observations
produce labelled unavailable values, never invented zeros or estimates.

## Required external configuration

1. Locate the MAT backend repository and any existing web authorization service.
2. Access to the existing Firebase Authentication project to register a web app,
   allow the chosen HTTPS sign-in domain and configure phone verification.
   Do not create a second Firebase user population accidentally.
3. Confirm production backend ownership enforcement and server-side analytics
   entitlement policy; add missing entitlement support in the backend project.
4. Select the MCP/login HTTPS host, authorization provider, token encryption
   store and approved MCP-client redirect registration process.
5. A consenting test account with known cloud fuel/expense history for end-to-end
   verification. Credentials must be entered in the browser, not shared in chat.

## Implementation sequence and acceptance checks

1. Add separate account API adapter and normalized models with fixture tests for
   pagination, ownership, schema changes, timeouts, body limits and expired auth.
2. Add pure report calculators with tests for partial fills between full fills,
   miles/km conversion, US/Imperial gallons, missing readings, rollback,
   cross-month allocation, time zones, mixed currencies and empty history.
3. Add chart rendering and tool schemas. Test image output, matching structured
   data, units, date ranges, coverage labels and no private unrelated fields.
4. Add hosted HTTP transport and maintained OAuth integration. Verify PKCE,
   redirect validation, consent denial, wrong audience, expiry, cross-user
   requests, refresh rotation and disconnect; enforce backend entitlement.
5. Run real sign-in and report comparisons against a consenting account in both
   intended clients. Verify that complete phone-local history is never claimed.
6. Update README, AGENTS, capabilities, examples and version together; create
   reviewed binary/source ZIPs without keys or private config. Leave Android
   untouched. Deploy only after the configured result is ready for review.

References:
- https://modelcontextprotocol.io/specification/latest/basic/authorization
- https://firebase.google.com/docs/auth/web/phone-auth
- https://api.myautotracker.app/openapi.json
