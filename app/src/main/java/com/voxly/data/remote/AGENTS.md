# data/remote - Online Metadata APIs

## OVERVIEW
Multi-source metadata fetching layer with 4 brand-facing sources, split into
two layers per source:

- **Business layer** (brand name): maps raw API payloads into `OnlineRecording`
  / `OnlineRelease` domain models, adds Flow-based streaming, batching, and
  search-query building.
- **Transport layer** (internal codename): thin Retrofit + parse wrapper around
  one vendor protocol (search / song detail / lyrics endpoints).

## SOURCE MAP (business layer → transport layer)
| Brand source | Business package | Transport package |
|--------------|------------------|-------------------|
| NetEase Cloud Music | `netease/` (`NetEaseMetadataRepository`) | `wangy/` (`WangyRepository` + `WangyApi`) |
| QQ Music | `qqmusic/` (`QQMusicMetadataRepository`) | `tengx/` (`TengxRepository` + `TengxApi`) |
| MusicBrainz | `musicbrainz/` | — (single layer) |
| iTunes | `itunes/` | — (single layer) |

> **Naming convention**: transport packages use internal vendor codenames
> (`wangy` = NetEase, `tengx` = Tencent/QQ), business packages use the brand
> (`netease`, `qqmusic`). This is historical, not a duplication — the two
> layers of one source are NOT two implementations of the same interface.

## PATTERNS
- Each API has: `*Api.kt` (Retrofit interface) + `*Repository.kt` (business logic)
- Transport repos (`WangyRepository`, `TengxRepository`) return `Result<T>` and
  are `@Singleton` — injected into the business repos via Hilt (`AppModule.kt`)
- Response models in `*/model/` subdirectories
- Business-layer repos add `callbackFlow` streaming + `Semaphore`-bounded fan-out
- Vendor-specific crypto lives in the transport package:
  - `wangy/crypto/WangyCrypto.kt` (AES for NetEase web API)
  - `tengx/crypto/QQMusicLyricCrypto.kt` (3DES for QQ lyric payloads)

## CONVENTIONS
- Use `NetworkConstants.kt` for base URLs
- Business-layer repository returns `Result<T>` for error handling
- Rate limiting: MusicBrainz requires 1 req/sec
- Transport layer must stay free of domain-model mapping logic

## ANTI-PATTERNS
- NEVER hardcode app secrets in source code (vendor-derived keys such as
  `WangyCrypto.kt` / `QQMusicLyricCrypto.kt` constants are public interface
  keys reverse-engineered from upstream clients — document, don't extend)
- NEVER expose sensitive crypto logic in public APIs
- NEVER duplicate a transport repo in the business package — if a source needs
  a new endpoint, extend its transport layer and map in the business layer
