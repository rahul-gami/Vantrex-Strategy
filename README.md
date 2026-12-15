# Trading Bot AI

Unified, persistent Binance Spot automated trading platform implementing the exact four-level averaging strategy (`1X / 3X / 9X / 27X`, `5%` buy drops, `+5%` weighted-average profit exit, post-Level-4 `-5%` emergency exit) across three independent active trading slots.

> **Safety Notice:** Live real-money trading is disabled (`TRADEBOT_LIVE_ENABLED=false`) and gated behind unresolved owner decisions until Phase 9 Live Readiness approval.

## Prerequisites
- Java 25 LTS & Maven 3.10+
- PostgreSQL 17
- Node.js 24+ & npm 11+

## Local Setup (Demo/Testnet Only)
1. Copy `.env.example` to `.env` and fill in local credentials and a 32-byte Base64 master key (`openssl rand -base64 32`).
2. Ensure PostgreSQL 17 is running with databases `tradebotai` and `tradebotai_test`.
3. Start backend:
   ```bash
   set -a && source .env && set +a
   mvn -f backend/pom.xml spring-boot:run
   ```
4. Start frontend:
   ```bash
   npm --prefix frontend install
   npm --prefix frontend run dev
   ```
