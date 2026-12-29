# LightTube for iPhone and iPad

Open LightTube.xcodeproj in Xcode 15 or newer. The deployment target is iOS 16. Select the LightTube target and your signing team, then choose a unique bundle identifier if required. Run on an iPhone for lock-screen and background transfer checks. The target uses only Apple frameworks. Info.plist enables audio background mode.

## Use

Paste a direct HTTPS link to media you have permission to use. Stream it, add the online link to Playlist, or choose Download original file. Supported extensions are MP3, M4A, AAC, WAV, FLAC, MP4, M4V and MOV. M3U8 streams are online only. Actual playback depends on the device's codecs and the server. Website pages, login-protected links and DRM extraction are outside this implementation.

Tap a finished download for Play, Add to playlist, Share or Delete. Downloaded tracks work offline. Adding a URL alone keeps the online version, which still needs connectivity. The app stores media in Application Support and saves the ordered playlist and download index locally. Private or expiring links can contain sensitive tokens. Removing the app deletes its local library.

Use Edit to reorder and remove entries. Play all or tap a track to start there. The active queue is a snapshot. Restart it to apply edits. Background video continues as audio. Use the system Now Playing controls to pause and change tracks.

## Device verification

1. Download two short files. Background the app during transfer, then confirm both files appear and cancellation removes an active transfer. iOS can defer background work or cancel it after a force quit.
2. Add the downloaded copies, reorder them and relaunch. Enable airplane mode and play both. Lock the phone before the first track ends and check automatic advance, pause, next and previous.
3. Stream a video. Background and return to the app, checking audio continuity and video restoration. Interrupt with a call and test headphones.
4. Check VoiceOver navigation and Dynamic Type. Try invalid links, an HTTP error, an unsupported codec and deletion of a downloaded playlist entry.
