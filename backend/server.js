/**
 * Companion backend endpoint for "All in One Download".
 * Exposes POST /api/fetch-reel powered by yt-dlp for extracting public Instagram Reel metadata & direct streams.
 *
 * Requirements:
 *   - Node.js 18+
 *   - npm install express cors
 *   - yt-dlp installed on PATH (https://github.com/yt-dlp/yt-dlp)
 *
 * Run:
 *   node server.js
 */
const express = require('express');
const cors = require('cors');
const { execFile } = require('child_process');

const app = express();
const PORT = process.env.PORT || 3000;

app.use(cors());
app.use(express.json({ limit: '64kb' }));

const ALLOWED_HOST_RE = /^https?:\/\/(www\.|m\.)?(instagram\.com|instagr\.am)\/(reel|reels|p|tv)\/[A-Za-z0-9_-]{5,32}\/?/i;

function sanitizeInstagramUrl(rawUrl) {
  if (typeof rawUrl !== 'string') return null;
  const trimmed = rawUrl.trim();
  if (!ALLOWED_HOST_RE.test(trimmed)) return null;
  const parsed = new URL(trimmed);
  parsed.search = '';
  return parsed.toString();
}

app.get('/health', (_req, res) => {
  res.json({ status: 'ok', service: 'all-in-one-download-fetcher' });
});

app.post('/api/fetch-reel', (req, res) => {
  const cleanUrl = sanitizeInstagramUrl(req.body && req.body.url);
  if (!cleanUrl) {
    return res.status(400).json({ error: 'Please provide a valid public Instagram Reel URL.' });
  }

  execFile(
    'yt-dlp',
    ['--dump-single-json', '--no-warnings', '--no-playlist', cleanUrl],
    { timeout: 25000, maxBuffer: 8 * 1024 * 1024 },
    (error, stdout, stderr) => {
      if (error) {
        const msg = (stderr || error.message || '').toLowerCase();
        if (msg.includes('private') || msg.includes('login required')) {
          return res.status(403).json({
            error: 'This Instagram account is private or requires login. Only public Reels are supported.'
          });
        }
        if (msg.includes('not found') || msg.includes('404')) {
          return res.status(404).json({ error: 'Reel not found or link expired.' });
        }
        return res.status(502).json({ error: 'Failed to fetch Reel metadata from yt-dlp.' });
      }

      try {
        const info = JSON.parse(stdout);
        const formats = Array.isArray(info.formats) ? info.formats : [];

        const best1080 = formats
          .filter((f) => f.ext === 'mp4' && f.vcodec !== 'none' && f.acodec !== 'none')
          .sort((a, b) => (b.height || 0) - (a.height || 0))[0];

        const best720 = formats
          .filter((f) => f.ext === 'mp4' && f.vcodec !== 'none' && (f.height || 0) <= 720)
          .sort((a, b) => (b.height || 0) - (a.height || 0))[0] || best1080;

        const bestAudio = formats
          .filter((f) => f.vcodec === 'none' && f.acodec !== 'none')
          .sort((a, b) => (b.abr || 0) - (a.abr || 0))[0];

        return res.json({
          title: info.title || 'Instagram Reel',
          creatorHandle: info.uploader_id ? `@${info.uploader_id}` : info.uploader || '@creator',
          caption: info.description || info.title || '',
          durationSeconds: Math.round(info.duration || 30),
          fileSizeBytes: (best1080 && (best1080.filesize || best1080.filesize_approx)) || 12000000,
          thumbnailUrl: info.thumbnail || null,
          videoUrl1080p: (best1080 && best1080.url) || info.url || null,
          videoUrl720p: (best720 && best720.url) || info.url || null,
          audioUrlMp3: (bestAudio && bestAudio.url) || null
        });
      } catch (_parseErr) {
        return res.status(500).json({ error: 'Could not parse yt-dlp metadata response.' });
      }
    }
  );
});

app.listen(PORT, () => {
  console.log(`All in One Download backend listening on http://localhost:${PORT}/api/fetch-reel`);
});
