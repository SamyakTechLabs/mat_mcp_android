> Retired prototype: the Android bridge was removed. This protocol is not exposed by v0.4, and no connection key is currently issued. Do not use this document as setup instructions.

# MAT runtime bridge protocol v2

This is the contract between this independent MCP project and a compatible installed
MAT Android app update with opt-in AI connections. Android source is maintained separately and is not needed
by consumers of this MCP package.

## Transport

Use an authorized ADB connection to the selected online device:

```text
adb -s SERIAL shell content call --uri content://PACKAGE.runtime.mcp --method METHOD --arg BASE64_JSON
```

Only allowlisted string arguments enter the command; do not accept arbitrary shell
commands, SQL, URLs, files, package names or Android user arguments. Allowed packages:
`com.samyaktechlabs.myautotracker` and its `.staging` variant. The bridge supports compatible release and debug builds. It requires `android.permission.DUMP` and independently accepts only
the shell UID (2000) or the app's own UID. Other callers are rejected.

## Methods and arguments

| Method | JSON arguments |
|---|---|
| `status` | `connectionKey` |
| `vehicles` | `connectionKey`; optional `page`, `limit` |
| `vehicle` | `connectionKey`, `vehicleId` string |
| `entries` | `connectionKey`, `vehicleId`, `kind` (`fuel`, `expense`, `service`), optional pagination |
| `maintenance` | `connectionKey`, `vehicleId`, optional pagination |
| `reminders` | `connectionKey`, `vehicleId`, optional pagination |

Every app read, including status, requires `connectionKey`, a 256-bit URL-safe
no-padding Base64 key (43 canonical characters). The MCP reads it from the server
`MAT_MCP_CONNECTION_KEY` environment variable and injects it internally; it is never
a tool schema field or result. Missing/invalid configuration fails before ADB access.
Device discovery and public catalog tools do not require a key.

The user enables access in Settings → AI connections and copies a newly generated
key. The provider authenticates before data access and again before returning results.
Missing, wrong or revoked keys return `CONNECTION_REQUIRED`. Rotation invalidates old
keys; disconnect/logout revokes access. No management/write tool exists, and there is
no debug or unauthenticated fallback. The app stores only a digest under its private
no-backup directory. Provider responses must never include the key. No raw key belongs
in source, logs, screenshots or shared configuration examples.

Vehicle IDs match `[A-Za-z0-9._:-]{1,200}`. Pagination values are JSON integers:
page >= 1, limit 1..100, defaults 1/20. Unknown methods/keys, write methods, numeric
vehicle IDs and invalid kinds are rejected. `--arg` is standard no-wrap Base64 of
UTF-8 JSON. No input extras are needed.

## Response

Android returns a Bundle with one `payload` string, standard no-wrap Base64 of UTF-8
JSON. It is parsed from the standard `Result: Bundle[{payload=...}]` console output.

```json
{"ok":true,"data":{"source":"running_android_app","capturedAt":"ISO_INSTANT","packageName":"PACKAGE"}}
```

Failure:

```json
{"ok":false,"error":{"code":"VEHICLE_LOCKED","message":"Safe user-facing explanation"}}
```

Raw JSON is limited to 192 KiB. Success data is an object; failure error is an object.
List results contain `data`, `page`, `limit`, `total`, `hasMore`, plus provenance.
Status includes `protocolVersion:2`, `readOnly:true`, `databaseReady` and
`premiumAnalyticsAllowed`.

## Semantics

Garage ordering/access uses the full unfiltered garage, preferred free-slot/fallback
and active-first ordering. Archived vehicles are excluded. Details/history/schedules/
reminders reject vehicles outside the accessible set. Do not treat listed locked
identity as authorization to read the locked vehicle.

Maintenance is calculated by the app's shared engine using preloaded normalized
records, preserving plan activation, manufacturer/cache/history estimate sources,
actual canonical km, confirmed status, forecast dates and manually added targets.
Inactive plans are previews. Forecast mileage is not an actual reading or confirmed
overdue. Reminders are independent of activation and include readable legacy
completion state. Service money is whole-visit cost, with saved minor units/currency.

The app bridge must never call compatibility reads that can retire legacy records.
It performs no ledger, preference, reminder, plan, delivery or file mutations.
Manufacturer reads may hydrate the separate normal catalog cache. Runtime reads
reflect committed records, not transient screen state. Export only allowlisted
projections, never complete entities, credentials or private files.

The app has a 20-second read deadline and bounded Binder wait. The MCP has a 25-second
subprocess deadline, 384 KiB combined output bound, and cancellation cleanup.
