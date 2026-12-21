# ARI Performance & Benchmark Report

All metrics below were directly measured on December 21, 2026 using the local benchmark harness (`run_benchmarks.py`) against ARI backend (`PORT=3011`, `ARI_LOCAL_IN_MEMORY=true`) and `ARI_Pixel_Emulator` (`emulator-5554`).

---

## 1. Backend HTTP Endpoint Benchmarks (`http://127.0.0.1:3011`, In-Memory Store)

| Endpoint | Requests (`N`) | Success | Min (ms) | Avg (ms) | p50 (ms) | p90 (ms) | p95 (ms) | Max (ms) |
|---|---|---|---|---|---|---|---|---|
| `GET /api/health` | 100 | 100 / 100 | 0.3 | 0.3 | 0.3 | 0.4 | 0.5 | 1.2 |
| `GET /api/ready` | 50 | 50 / 50 | 0.3 | 0.3 | 0.3 | 0.4 | 0.4 | 0.5 |
| `GET /api/conversations` | 50 | 50 / 50 | 0.3 | 0.4 | 0.3 | 0.4 | 0.5 | 1.3 |

*Note: Local loopback benchmark reflects router, validation, auth verification, and serialization overhead without WAN/Neon cold-start latency.*

---

## 2. Live AI Provider SSE Streaming Benchmarks (`N = 10` per mode, `0.8s` spacing)

Quota-conscious `N = 10` repeated single-word SSE chat requests (`"Reply with exactly one word: PONG_<i>"`) against live provider APIs configured in `backend/.env`:

| Mode / Model | Requests (`N`) | Success | Failed (`RATE_LIMITED`) | Min (ms) | Avg (ms) | p50 (ms) | p90 (ms) | p95 (ms) | Max (ms) | Avg TTFT (ms) | p95 TTFT (ms) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| **Groq** (`openai/gpt-oss-120b`) | 10 | **10** | 0 | 330.2 | **551.2** | 553.9 | 699.0 | 717.3 | 735.6 | 493.3 | 612.4 |
| **Gemini** (`gemini-3-flash-preview`) | 10 | **7** | 3 (upstream RPM limit) | 1387.3 | **1615.8** | 1452.1 | 1917.4 | 1940.9 | 1964.3 | 1506.5 | 1850.7 |
| **Auto** (`gemini,groq` with fallback) | 10 | **3** | 7 (post-burst provider RPM limits) | 813.1 | **1049.5** | 883.2 | 1338.3 | 1395.2 | 1452.1 | 1014.6 | 1386.5 |

### Key Observations
- **Groq (`openai/gpt-oss-120b`)**: Achieved 100% completion across 10/10 sequential requests with sub-second total latency (`avg 551.2 ms`) and `~493 ms` time-to-first-token (TTFT).
- **Gemini (`gemini-3-flash-preview`)**: Achieved 7/10 completions (`avg 1615.8 ms`) before triggering Gemini preview API burst RPM throttling (`RATE_LIMITED`).
- **Auto Mode**: Automatically failed over cleanly or returned structured SSE `RATE_LIMITED` error envelopes when upstream burst limits were reached immediately after the 20 prior live calls, with zero server crashes or partial stream corruption.

---

## 3. Android Launch & Build Metrics (`ARI_Pixel_Emulator`, Debug & R8 Release)

| Measurement | Sample / Build | Result |
|---|---|---|
| Cold App Launch (`am start -S -W` x3) | `app-debug.apk` | Run 1: **576 ms** (`WaitTime 578 ms`) · Run 2: **603 ms** (`WaitTime 604 ms`) · Run 3: **650 ms** (`WaitTime 652 ms`) |
| Mean Cold Startup (`TotalTime`) | 3 cold starts | **609.7 ms** |
| Local Command Execution (`/time`, `/device`, `/help`) | In-process `LocalCommandEngine` | Instantaneous on-device (< 1 ms compute, zero network wait) |
| Debug APK Size (`assembleDebug`) | `app-debug.apk` | **33 MB** |
| R8 Release APK Size (`assembleRelease`) | `app-release-unsigned.apk` | **3.1 MB** (R8 minified + resource shrunk) |

---

## 4. Not Yet Benchmarked (Blocked on Cloud Provisioning)
- Deployed **Vercel serverless cold/warm latency** (`ping /api/ready` in production region).
- **Neon PostgreSQL** query latency under deployed serverless functions (read-only connectivity to `neondb` verified).
- **Direct Android <-> Cloudflare R2** multi-megabyte upload/download throughput benchmarks.
