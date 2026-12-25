# PhonePro

Source uploaded 2026-12-25 from the owner's PC (`D:\App\DevAdminPanel\PhonePro`), code only.

Contents: Spring Boot backend (`backend/`), Android companion (`android/`), desktop shell (`desktop/`, `desktop-native/`), installer scripts (`installer/`), docs.

Excluded by design: secrets (`secrets.env`, `key.properties`, signing keystore), build output, installer packages, runtime data. Secrets come from the environment — see `backend/src/main/resources/application.yml`. Building from a clean clone is not yet verified.
