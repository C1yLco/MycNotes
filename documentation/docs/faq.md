---
title: ❓ FAQ
sidebar_position: 9
---

# FAQ - Frequently Asked Questions

This page answers common questions about MycNotes. If you don't find the answer you're looking for, see the [project repository](https://github.com/C1yLco/MycNotes).

## General Questions

### What is MycNotes?

MycNotes is a minimalistic yet powerful note-taking app for Android. It builds on [NotallyX](https://github.com/Crustack/NotallyX) and [Notally](https://github.com/OmGodse/Notally). The app focuses on providing a clean, intuitive interface while offering rich functionality.

### Is MycNotes free?

Yes, MycNotes is completely free and open-source. There are no in-app purchases, subscriptions, or advertisements.

### What devices does MycNotes support?

MycNotes supports Android devices running Android 7.0 (Nougat, API level 24) and above.

### Where can I download MycNotes?

Check [MycNotes Releases](https://github.com/C1yLco/MycNotes/releases) for published builds.
Store listings for NotallyX belong to a separate app.


## Data and Privacy

### Where are my notes stored?

Your notes are stored locally on your device. MycNotes does not upload your data to any cloud service unless you explicitly use a cloud storage service to back up your notes.

### Does MycNotes collect any data about me?

No, MycNotes does not collect any personal data or usage statistics. Your notes remain private on your device.
For the up-to-date privacy policy, see [Privacy-Policy](https://github.com/C1yLco/MycNotes/blob/main/Privacy-Policy.md)

### What happens to my notes if I uninstall the app?

If you uninstall MycNotes, your notes will be deleted unless you've created a backup. We recommend creating a backup before uninstalling the app.

### Can I transfer my notes to a new device?

Yes, you can use the backup and restore feature to transfer your notes to a new device:
1. Create a backup on your old device
2. Transfer the backup file to your new device
3. Install MycNotes on your new device
4. Use the import backup and settings feature to import your notes

## Features and Usage

### Can I sync my notes across multiple devices?

MycNotes does not synchronize individual notes in real time. You can opt in to encrypted backups using your own WebDAV or S3 endpoint, then restore a backup on another device. See [Backups](features/backups.mdx).

### Can I recover deleted notes?

When you delete a note, it is moved to the "Deleted" folder (Bin/Trash). If you delete notes from the "Deleted" folder, they are permanently removed.
If you've accidentally deleted a note permanently, you can restore it from a backup if you have one. Otherwise, permanently deleted notes cannot be recovered.

### Why are my checked list items moving to the bottom?

By default, MycNotes automatically sorts checked items to the bottom of lists. You can disable this feature in "Settings" > "Behavior" >  "Sort List items".

### Can I use MycNotes for password storage?

While you can lock the app itself, I don't recommend using MycNotes as a password manager. Dedicated password management apps offer more security features specifically designed for storing sensitive credentials.

### How do I create a reminder for a note?

1. Inside a Note, tap the '...' button in the bottom right corner
2. Tap "Reminders"
3. Select a date and time for the reminder
4. Select if the reminder should repeated and if yes in what interval
5. Tap "Save"
6. When the configured point in time is reached, you will get a notification for the note

### Can I change the font in notes?

Currently, MycNotes uses the system font and doesn't support changing to different fonts. However, you can use change the text size in "Settings" > "Appearance" > "Text Size"

## Troubleshooting

### The app crashed. What should I do?

If MycNotes shows the crash screen, you can review and copy the crash log there.
Opening the source repository does not attach or send any diagnostics. Review
logs for private information before sharing them manually.

### My notes disappeared. How can I recover them?

If your notes have disappeared, try the following:
1. Restart the app
2. Check if you're viewing a specific label (check the sidebar)
3. Try searching for your notes
4. Restore from a backup if available

### Why can't I create or edit notes?

This could be due to:
1. Storage permission issues - check that MycNotes has storage permissions
2. Storage space - ensure your device has available storage
3. App data corruption - try clearing the app cache (not data) in your device settings

### The app is slow. How can I improve performance?

If you're experiencing performance issues:
1. Reduce the number of notes by archiving or deleting unnecessary ones
2. Disable auto-sort for checked items if you have very long lists
3. Ensure your device has sufficient free storage

## Beta Testing and Development

### How can I check for prereleases?

Check the [project release page](https://github.com/C1yLco/MycNotes/releases)
for any published prereleases.

### How can I contribute to MycNotes?

See our [Contribution Guidelines](contributing.md) for information on how to contribute to the project.

### I found a bug. What information should I collect?

Note the app version, Android version, and steps to reproduce the issue. If you
choose to share logs, review them first for private information.
