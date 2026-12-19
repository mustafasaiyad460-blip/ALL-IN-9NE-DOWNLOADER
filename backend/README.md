# All in One Download — `/api/fetch-reel` Backend

This companion server extracts direct public Instagram Reel streams and metadata using `yt-dlp`, cleanly separated from the Android app's Gemini AI layer.

## Quick Start

1. Install **Node.js 18+** and **yt-dlp**.
2. Install dependencies and start:
   ```bash
   npm init -y
   npm install express cors
   node server.js
   ```
3. In the Android app, go to **Settings → Media Fetch Backend**:
   - Disable **Demo Mode**
   - Enter your endpoint URL:
     - Android Emulator: `http://10.0.2.2:3000/api/fetch-reel`
     - Deployed HTTPS server: `https://your-domain.example/api/fetch-reel`
   - Tap **Save Endpoint**
