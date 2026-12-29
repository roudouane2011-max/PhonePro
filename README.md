# PhonePro

Source uploaded 2026-12-25 from the owner's PC (`D:\App\DevAdminPanel\PhonePro`), code only.

Contents: Spring Boot backend (`backend/`), Android companion (`android/`), desktop shell (`desktop/`, `desktop-native/`), installer scripts (`installer/`), docs.

Excluded by design: secrets (`secrets.env`, `key.properties`, signing keystore), build output, installer packages, runtime data. Secrets come from the environment — see `backend/src/main/resources/application.yml`. Building from a clean clone is not yet verified.

1.3.9: EL GOLEA CLOUD store licence refresh — the local key
(`activation-key.txt` from the personalised installer, or an `ELG-PHONE-...`
key typed in the activation field) is re-checked against
`POST https://elgoleadevl.com/api/storefront/licenses/verify-local-key` at
startup, on sync-license and in the periodic refresh, so a trial converted
to the annual licence in the store extends the install with no reinstall.
Offline keeps the local licence untouched. The login/licence screen links
to the store (https://elgoleadevl.com) to buy/renew the annual licence.
