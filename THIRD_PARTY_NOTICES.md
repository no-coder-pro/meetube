# Third-party notices & attributions

MeeTube bundles or depends on third-party software and data. This file collects
the required attributions and license notices.

MeeTube is Copyright (C) 2026-present yashoncode, licensed under the GNU General
Public License, version 3 (see [`LICENSE`](LICENSE)).

Additional permission under GNU GPL version 3 section 7: if you modify this
program, or any covered work, by linking or combining it with j2v8 (or a
modified version of it), containing parts covered by the terms of the Eclipse
Public License 1.0, the licensors of this program grant you additional
permission to convey the resulting work.

## Community data services

MeeTube can query the following community services. Their **data** is licensed
separately from their code, and MeeTube uses it under those terms:

- **SponsorBlock** — sponsor-segment data © SponsorBlock and its contributors,
  licensed under **CC BY-NC-SA 4.0**
  (https://creativecommons.org/licenses/by-nc-sa/4.0/).
  API: https://sponsor.ajay.app · Project: https://github.com/ajayyy/SponsorBlock
  MeeTube uses this data unmodified to skip segments; it does not redistribute
  the database. MeeTube is a non-commercial, free, open-source project.
- **DeArrow** — title/thumbnail branding data © DeArrow and its contributors,
  licensed under **CC BY-NC-SA 4.0**.
  API: https://sponsor.ajay.app/api/branding · Project: https://dearrow.ajay.app
  Used unmodified and non-commercially.
- **Return YouTube Dislike** — dislike-count data via
  https://returnyoutubedislikeapi.com (https://returnyoutubedislike.com).
  Used read-only, per the project's public API.

> These services are operated by their respective projects and are **not**
> affiliated with MeeTube. MeeTube's non-commercial status is a condition of
> using the SponsorBlock/DeArrow data (the NC term); do not add advertising,
> paid tiers, or other commercial monetization without re-evaluating these
> licenses.

## Bundled / vendored code

- **DoubleTapPlayerView** (`doubletapplayerview-media3/`) — © Vincent Kammerer,
  **MIT** (https://github.com/vkay94/DoubleTapPlayerView). MeeTube vendors a
  media3-rebased fork. See [`doubletapplayerview-media3/LICENSE`](doubletapplayerview-media3/LICENSE).
- **Slidr / SlidableActivity** (`slidableactivity/`) — © r0adkll, **Apache-2.0**.
  See [`slidableactivity/LICENSE.md`](slidableactivity/LICENSE.md).
- **filepicker-lib** (`filepicker-lib/`) — **Apache-2.0**.
  See [`filepicker-lib/LICENSE`](filepicker-lib/LICENSE).

## Submodules

- **MediaServiceCore** and **SharedModules** — © yuliskov, **MIT** (same license
  as SmartTube). MeeTube uses its own forks of these repositories.
  - SharedModules bundles **j2v8** (© EclipseSource, **Eclipse Public License
    v1.0**) and **Apache Commons IO** (**Apache-2.0**); their notices are
    preserved inside those directories.

## MeeTube

- **Kyant backdrop** (github.com/Kyant0/backdrop v2.0.0) — © 2025 Kyant,
  **Apache-2.0**. The rounded-rect refraction-with-dispersion and highlight AGSL
  shaders in `mobile/src/stmobile/java/com/newtube/mobile/ui/common/GlassView.java`
  are ported from it (as vendored by BitChord, github.com/kushagrasinghx/BitChord).
- **MIT KEMAR HRTF measurements** (compact set): © 1994 MIT Media Laboratory,
  Bill Gardner and Keith Martin; free to use with credit. MeeTune's Spatial sound
  head model (`MeeTuneHrtf.java`, made by `tools/kemar_hrtf.py`) is derived from it.

## Upstream

MeeTube started from code by **SmartTube** (https://github.com/yuliskov/SmartTube)
and **NewTube** (https://github.com/aleixrodriala/newtube). That code is under the
MIT License below, and its notice is kept as the license requires. MeeTube is not
affiliated with or endorsed by SmartTube's or NewTube's developers, Google, or
YouTube. "YouTube" and "Android" are trademarks of Google LLC.

```
MIT License

Copyright (c) 2020-present yuliskov

Permission is hereby granted, free of charge, to any person obtaining
a copy of this software and associated documentation files (the
"Software"), to deal in the Software without restriction, including
without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to
permit persons to whom the Software is furnished to do so, subject to
the following conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```
<!-- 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
 -->
