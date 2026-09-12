# Runna account linking

Local acceptance follow-up: the production developer setup-file import has been removed. Opening connection status or starting phone handoff removes any leftover `runna-session-import.json` without parsing it or replacing the encrypted account. Deletion failure is surfaced rather than accepting the obsolete credentials. New accounts use verified phone handoff only; sign-out also removes leftover setup material. This cleanup does not revoke any server session.

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Implemented 2026-09-11 for PW-001. This is the current linking design; RUNNA-SIGN-IN.md retains earlier investigation and provisioning history. **Real account authentication and paired-device delivery remain unverified.** Both linking builds are installed on emulators only. The physical phone still has the preceding account-screen build while the user tests sign-in privately; the watch is not advertising debugging.

## User flow

1. Install matching Pace Watch builds on the paired phone and watch (same app ID and signing certificate).
2. On the phone, open Pace Watch → Runna account and sign in with the existing email/password flow. The phone verifies access and encrypts its session.
3. On the watch, open Runna connection → Receive from phone. Keep the screen open. The receive window lasts at most two minutes; Cancel leaves it immediately.
4. On the phone, tap Find watch, choose the named watch and confirm Link watch. The confirmation says it replaces an account already stored on that watch.
5. Success appears only after the watch has independently verified the token against Runna and committed its encrypted session. Open Training plan on the watch to fetch workouts.

A timeout or cancelled transfer is unconfirmed: the watch may have completed storage before its response was lost. Check the watch before retrying. Cancelling the receive window closes that attempt; a new attempt has a different challenge. Phone sign-out removes the phone's session only; watch sign-out removes the watch's session only. Neither action revokes other official Runna sessions. Social sign-in and additional provider challenges remain unsupported in this personal prototype.

## Protocol and storage

The phone and watch use Wear Data Layer MessageClient RPC, not persistent DataItems. A watch advertises `pace_watch_account_link_v1` only for an explicit receive attempt and registers a live RPC listener. No exported background credential receiver was added. The shared transport codec is beside the existing backup codec in the lower-level `:backup` module; presentation and recording logic remain prohibited from accessing it.

`/pace-account/v1/hello` returns a fresh UUID challenge and binds the window to one sending node. `/pace-account/v1/offer` contains version 1, that challenge, a unique request ID, a millisecond timestamp and exactly issuer/clientId/idToken/refreshToken strings. UTF-8, types, size (at most 96,000 bytes), UUIDs and a two-minute timestamp tolerance are checked. The window uses monotonic time, accepts only its bound node/challenge and allows one claim. Unsupported, expired, closed and replayed offers cannot reach the session importer.

Before transfer the phone renews and verifies its stored session. The watch validates the known issuer/client/ID-token structure and fresh expiration, verifies Runna API access, rechecks the receive/recording guards, and writes AES-GCM ciphertext to the existing Keystore/AtomicFile storage. Prior storage remains intact if verification fails or the window closes before commit. This is structural JWT validation plus server verification, not a new independent signature verifier.

The acknowledgement contains only version, `stored` status and the matching request ID. A generic rejection contains no provider details or credentials. Transport byte arrays are cleared after handling; immutable JSON/JVM strings cannot be guaranteed erased. No real credentials were used in tests or recorded in workspace artifacts. Message transport is provided by Play services between matching applications/signatures; physical transport validation is still required.

The watch removes listener/capability registrations when finishing or cancelling, including cleanup callbacks for registrations that complete late. Cleanup failures can leave stale discovery information temporarily; a stale advertisement cannot create a valid receive window or confirmed receipt. Navigation and starting a recording cancel the account operation, and the importer checks that no recording is active before commit. Simultaneous physical run-start/OS lifecycle behavior remains part of device validation.

## Verification

- 119 JVM tests pass across the four modules, including five wire/window cases, three receipt/commit-order cases, a recording-start cancellation case and two phone link-state cases.
- 32 watch Android tests and six phone Android tests pass. New watch tests cover verification before encrypted storage, later renewal, rejected/closed-window preservation and invalid/expired inputs never reaching network/storage.
- Both apps build and pass lint. Final UI review uses the actual views/ViewModels with synthetic repositories, normal and 1.3 font sizes, explicit confirmation/cancellation and receipt states. It does not simulate a real wireless transfer.
- Evidence: `audit/account-link-verification.json`, `audit/watch-link-instrumentation.txt`, `audit/phone-link-instrumentation.txt`, `ui-review/phone-account-result.json`, `ui-review/watch-account-result.json`.

PW-001 remains Partial until own-account and physical paired-device validation pass. This work does not implement completed-run upload (PW-003); that remains the next core workflow implementation.

Official references checked 2026-09-11: [MessageClient](https://developers.google.com/android/reference/com/google/android/gms/wearable/MessageClient), [RPC service](https://developers.google.com/android/reference/com/google/android/gms/wearable/MessageClient.RpcService), [Wear authentication](https://developer.android.com/training/wearables/apps/auth-wear). Google documents that RPC returns the peer's response, with a one-minute timeout, whereas successful sendMessage alone does not prove delivery. Technical interoperability is distinct from permission to distribute a Runna integration.
