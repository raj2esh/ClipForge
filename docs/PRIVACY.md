# Privacy

ClipForge is fully offline.

* **No network**: the manifest declares no `INTERNET` permission. There is no analytics, crash-reporting, ad or account SDK.
* **Your media never leaves the device.** Projects (JSON manifests) are stored in the app's private storage (`filesDir/projects`). Source videos/photos/audio are *referenced* through Storage Access Framework URIs with persisted read access; when a provider can't grant durable access a private copy is made inside the project folder.
* **Backups**: `allowBackup=false`, so project data is not uploaded to Google backup.
* **Permissions**
  | Permission | Why | When |
  |---|---|---|
  | `RECORD_AUDIO` | voice-over recording | requested the first time you tap Record; the recorder writes a WAV into the project and nothing else |
  | `POST_NOTIFICATIONS` | export progress notification | optional; export works without it |
  | `FOREGROUND_SERVICE` (+ `MEDIA_PROCESSING`/`DATA_SYNC`) | keep an export running in the background | only during an export |
  No broad storage permission, no location, contacts, camera, or phone state.
* **Exports** are written to `Movies/ClipForge` via MediaStore, visible in the gallery. Sharing uses the system Sharesheet and only happens when you choose it.
* **Ads**: none. `monetization/AdGateway` is an interface with a `NoAds` implementation. If an ad SDK is ever added it will be disclosed here, will not run inside the editor or around exports, and will need its own consent flow.
* **Deleting data**: deleting a project removes its folder (manifest + recordings + private copies). Settings → Clear cache removes thumbnails, waveforms and temp exports. Uninstalling removes everything except exported videos in `Movies/ClipForge` (and your originals).
