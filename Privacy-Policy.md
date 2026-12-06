## Privacy Policy

MycNotes is an open-source fork of NotallyX. No registration is required. The app does not collect analytics, usage statistics, or precise location. Notes and attachments are stored on your device.

### Network access

MycNotes starts with app network access off. In **Settings → Privacy and network**, you can allow network access for remote backups. Only HTTPS operations for your S3 or WebDAV destination are allowed, including connection tests, encrypted backup uploads, backup maintenance, and browsing or downloading backups for restore. Scheduled uploads also require an enabled remote backup schedule. Turning network access off blocks new requests and cancels active backup connections. A request the server has already received may still complete there.

MycNotes retains Android's `INTERNET` permission to support these optional backup operations. It does not fetch remote images, generate network link previews, or check for updates itself.

### Backup and sharing

When you use remote backup, your chosen storage provider receives your connection details and encrypted backup files. The provider can see metadata such as your IP address, backup size, and time of access. If you open a link in another app or choose a document provider to import, export, or store files, that app or provider may use its own network connection and privacy policy. Android's system backup is managed separately by Android.

The recent network activity log keeps the last 50 authorized request attempts on this device. Each entry includes the time, destination host and port, and purpose. If HTTPS is authenticated, it also records whether the request used standard HTTPS, verified hybrid PQ/T, or permitted standard HTTPS fallback. The log omits paths, credentials, and note contents. Entries record attempts and can include failed connections.

### Project information

See the [MycNotes source repository](https://github.com/C1yLco/MycNotes). The
upstream [NotallyX privacy policy](https://github.com/Crustack/NotallyX/blob/main/Privacy-Policy.md)
describes a different app.
