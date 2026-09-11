# Runna sign-in for Pace Watch

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Latest implementation: [ACCOUNT-LINK.md](ACCOUNT-LINK.md) describes the phone/watch linking flow. The dated sections below retain investigation history. Phone/watch paired-device validation is still pending.

## Validated 2026-09-10
The user's diagnostic phone session uses Cognito issuer https://cognito-idp.eu-west-1.amazonaws.com/eu-west-1_JnmTqFzZt and public client ID 2lfq5ub9movh0sfr47g1dff0nd. These are identifiers, not user secrets. Exact private MMKV keys cognitoIdToken/cognitoRefreshToken were read after v4 CRC validation and latest-entry/deletion handling. No credential values were printed or placed in workspace files.

An independent desktop InitiateAuth REFRESH_TOKEN_AUTH request succeeded (HTTP200). The refreshed ID token retained the same issuer,client,subject and had 86400-second lifetime. No replacement refresh token was returned. Refresh-token expiry remains unknown; session revocation/expiry will require reconnecting. Using that raw ID token in Authorization at https://graphql.prod.api.therunbuddy.co.uk/graphql returned HTTP200 without GraphQL errors for userProfile{id} and getActiveOrderForAppleWatch{id}. No workout was uploaded in this test. Evidence: ../runna-probe/watch-auth-report.json and check_watch_auth.py. Session backup is DPAPI encrypted under LOCALAPPDATA/RunnaWatchTools/private/runna-watch-session.dpapi, outside workspace.

Static client also contains a newer Marshal authentication path with Cognito fallback. This implementation is deliberately scoped to the observed Cognito session; it does not claim Marshal support or permanent API compatibility.

## Implemented watch feature
Main screen controls -> Runna connection opens an unexported activity. Actions: Connect phone session, Check connection, Sign out, Back. Connection checks force renewal and query only profile/active-plan presence. No password UI, no automatic recording upload, and no plan-download replacement yet.

RunnaSession stores AES-GCM ciphertext in noBackupFilesDir with an AndroidKeyStore AES key and fixed associated data. AtomicFile protects updates. Imported data is validated for the known issuer/client/token-use; JWT payload inspection is a structural guard, not local signature verification. Runna/Cognito validate the credentials over HTTPS. Refreshed subject must match and expiration must remain in the future. Redirects are disabled. Error messages exclude tokens and raw server bodies. Sign out deletes both encrypted and pending local session data and the encryption key; it does not revoke the phone's session. Network work runs off the main thread.

## Developer setup (current first version)
1. Install app/build/outputs/apk/debug/app-debug.apk on the watch without interrupting a workout.
2. With phone diagnostic Runna signed in and both devices paired to ADB:
   python connect_runna.py --phone PHONE_SERIAL --watch WATCH_SERIAL
3. On Pace Watch open Runna connection -> Connect phone session. This consumes the app-private pending setup JSON, encrypts it with Keystore, renews the session, and verifies access.
4. Confirm pending setup file deleted and encrypted file present. Check connection again with phone disconnected to validate watch-side independence.

The helper accepts only model SM-L715U, reads only the diagnostic phone's known session keys, transfers through ADB stdin into watch-private temporary storage using dd, and renames after successful transfer. No credentials in command-line arguments/shared storage/workspace. Before pressing Connect, the setup file is temporarily plaintext within the debug watch app's sandbox. Keep debugging access trusted; sign-out removes pending data too. This is developer setup, not a completed phone companion login experience.

Current installation status: built, not installed or tested on watch this turn; only phone advertised Wireless debugging. Build assembleDebug,testDebugUnitTest,lintDebug succeeded,10tests0failures. Contract test covers renewal boundary and wrong issuer/client/token-use/malformed tokens. On-watch Keystore, network and UI validation remains outstanding.

## Path to normal phone-assisted setup
Android officially supports authentication token transfer from a companion over Wear Data Layer. Its package name AND signing certificate must match across phone/watch. Current com.runbuddy.probe and dev.wilson.pacewatch do not match, so simply adding Data Layer to these two binaries will not connect them. Options: a matching Pace Watch phone companion with its own authenticated sign-in, or an explicitly secured handoff from the diagnostic app into that companion. Do not expose a generic exported token receiver or assume the official Runna app shares its private session.

A future independent sign-in must validate the actual provider challenge flow/callback registration first (Cognito SRP/social/Marshal), then implement an appropriate phone-browser or companion experience. Do not fabricate third-party OAuth client credentials or claim our package has registered callbacks. Current successful session-renewal proof is enough for personal prototype provisioning but does not establish a public Runna integration.

References checked: https://docs.aws.amazon.com/cognito/latest/developerguide/amazon-cognito-user-pools-using-the-refresh-token.html ; https://developer.android.com/training/wearables/apps/auth-wear ; https://developer.android.com/training/wearables/data/overview

Provisioning transport validation: ADB exec-out did not deliver stdin as expected in a synthetic test. Fixed to exec-in with exact byte count,30-second command timeout, and byte-for-byte private readback before rename. Synthetic exec-in roundtrip passed and temporary phone test file was removed. No session values were used for this transport test.

## PW-001 email contract discovery and adapter — 2026-09-11

The earlier sections describe historical developer provisioning. The matching phone companion now exists (see PHONE-BACKUP.md), but normal account setup is still incomplete.

The bounded static trace `../runna-probe/signin-password-contract.hasm`, function 48913, shows Runna's app-specific email handler reading username/password, trimming and lowercasing username, and invoking Amplify `signIn` with `options.authFlowType = USER_PASSWORD_AUTH`. It then checks `isSignedIn`. This is stronger evidence than generic SDK flow availability, but does not prove current server configuration or that all accounts use this path. Marshal/social/challenge handling remains separate. No login request was made to the live service in this step.

`phone/.../data/RunnaPasswordAuth.kt` implements that email InitiateAuth request as an independently written native adapter. It uses the already observed public Cognito client/issuer. OkHttp matches the watch's existing version; requests are asynchronous, cancel with the calling coroutine, have a 30-second total timeout, and disable redirects and automatic connection retries. Responses are bounded to 128 KiB even without Content-Length. Successful responses need a structurally valid ID token for the observed issuer/client, future expiry, nonblank subject and a refresh token. These are structural checks, not independent JWT signature verification. A Runna API check must precede future storage/transfer.

Additional challenges never become successful login. The adapter reports fixed error categories for rejected credentials, additional steps, throttling, service/network failure and malformed responses. It omits provider messages and exception causes; session toString is redacted. Passwords are not persisted or logged. JSON/HTTP libraries necessarily create temporary immutable password representations; callers must clear their own input buffers without claiming complete memory erasure.

Validation: nine adapter tests plus the existing four phone tests pass; phone build and lint pass. Tests cover observed payload and exact password preservation, username normalization, challenge rejection, error sanitization, malformed/wrong/expired tokens, missing refresh token, invalid inputs, cancellation closing the call, network errors, and bounded/closed unknown-length response bodies. Evidence: `audit/phone-signin-adapter.json`. TDD began with test compilation failing because the adapter API did not exist; this was not a behavioral assertion failure.

This is an internal adapter, not an exposed sign-in feature. The phone account screen, encrypted session repository, renewal/sign-out, Runna verification, secure paired-watch transfer and physical own-account validation remain required before PW-001 can be closed. No credentials were requested or used in tests, and no APK was installed in this step.

Protocol reference: [AWS InitiateAuth](https://docs.aws.amazon.com/cognito-user-identity-pools/latest/APIReference/API_InitiateAuth.html), checked 2026-09-11, documents AuthenticationResult versus additional ChallengeName responses.

## PW-001 phone account flow — 2026-09-11 (supersedes adapter-only status above)

The phone companion now exposes **Pace Watch → Runna account**. Native fields are owned only by the activity, excluded from saved instance state and cleared when leaving/submitting. The real screen uses FLAG_SECURE; a separate debug-only synthetic preview supplies no HTTP/storage adapter. The ViewModel owns the submitted CharArray until completion/cancellation, clears it, coalesces duplicate submissions and serializes sign-out after cancelling any in-flight operation. Credentials and tokens are absent from presentation state.

PhoneAccountStore performs authentication and then queries `userProfile { id }` using the raw ID token before committing anything. API errors or an invalid response retain the previous stored session. AES-GCM with an Android Keystore key protects an AtomicFile in noBackupFilesDir (`runna-account.enc`); credentials are not added to recording backups or preferences. Check connection renews through REFRESH_TOKEN_AUTH, verifies the refreshed token belongs to the same subject and verifies API access before replacing storage. A missing replacement refresh token retains the prior one. Revoked credentials are reported with a fixed error; the saved session remains removable. Sign-out deletes local ciphertext and its key and does not revoke the official app's or watch's other sessions.

The account screen distinguishes a previously verified saved session from a current connection check. It currently signs in on the phone only and says so explicitly. Unsupported social/additional verification flows produce an actionable limitation instead of a false connected state. Successful live email sign-in remains unverified until the user tries it in the app; no real passwords were requested in chat or used in automated checks.

Evidence: `audit/phone-account-verification.json`; all 108 JVM tests across core, backup, watch and phone pass (18 phone tests). Both apps build/lint. Six phone Android tests pass, including four real Keystore/AtomicFile cases, credential recreation/FLAG_SECURE and the original backup export test. The destructive synthetic account-storage tests are explicitly restricted to the phone emulator and cannot clear an account on physical Samsung hardware. Local UI review includes sign-in, rejected credentials, check, sign-out confirmation/cancellation, password clearing and normal/1.3 font scaling. Phone backup TCX/ZIP save flows were rechecked after adding the account entry point.

The final phone APK was installed successfully on the connected SM-S947U and the normal companion opened. The user has been asked to sign in privately; no phone screen or logs are being captured during that step. The watch was not updated here. PW-001 remains Partial until secure watch handoff and actual own-account/device validation are complete.

### Next: explicit watch handoff

Use the matching application ID and signing certificate already established for backup transfer. Prefer transient MessageClient requests for credentials, with a user-visible linking action, a selected/reachable watch, bounded/versioned payload and an acknowledgement only after the watch verifies and encrypts the session. Do not use a permanently synchronized DataItem for secrets, broadcast plaintext tokens, or silently replace an active recording's account context. Keep network verification outside UI/recording threads. Define timeout/disconnect behavior as unconfirmed, not success; retries must be safe. Sign-out must not allow a delayed link response to restore a cancelled session. The phone-to-watch path still requires implementation and real radio validation.

Official references checked 2026-09-11: [Wear authentication](https://developer.android.com/training/wearables/apps/auth-wear), [Data Layer client types](https://developer.android.com/training/wearables/data/client-types), [Data Layer overview](https://developer.android.com/training/wearables/data/overview). Google documents token transfer through this layer and message request/response without persistence; this does not establish any third-party Runna distribution permission.
