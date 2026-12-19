# PE Desk — Press Enterprise S3 archive audit

Live HEAD/GET audit of `pages.pressenterpriseonline.com`, 2011-12-01 through **2026-12-18** (edition date). Every request sent `Referer: https://www.pressenterpriseonline.com/`. Missing keys return **HTTP 403** `AccessDenied` XML, not 404. With that Referer, HTTP 200 means the object exists. Without the Referer, even real objects return 403.

Scanned **5,181** calendar days (2012-10-12 .. 2026-12-18) for the complete-edition PDF and the front-page preview. No request errors left unresolved. No redirects. No `Content-Type: text/html` objects.

---

## 1. Confirmed archive boundaries

| Edge | Result |
|---|---|
| Earliest edition | **2012-10-12** (Friday). PDF and front preview both exist. |
| Day before | **2012-10-11 and every day 2011-12-01 .. 2012-10-11: absent** (PDF, `-300W.jpg`, unsuffixed `.jpg`, `-150W.jpg`). |
| Older spot checks | 2000, 2005, 2008, 2009, 2010, 2011 sample dates: absent. Alternate prefixes (`/PE/`, `/editions/`, unpadded month/day, `downloads.` bucket, `.PDF` extension): absent. |
| Latest edition | **2026-12-18** (Friday). PDF 19,358,212 bytes, front JPG 91,777 bytes. **2026-12-19 does not exist yet.** |

There is nothing on this bucket before 2012-10-12 under the current or the older filename patterns below. The paper’s own history says they have printed 365 days/year since 1995; that older run is **not** in this S3 bucket (the public site points extended history at Newspapers.com).

---

## 2. Newly discovered assets / naming rules

Bucket listing (`?list-type=2`) is **AccessDenied**. No `index.json`, `manifest.json`, `pages.json`, `toc.json`, `edition.xml`, or per-day JSON/XML was found (root, `content/`, or the day folder). The public website (`/archive`, `/daily/MMDDYY/...`) is an article CMS plus a Newspapers.com extended archive. It does not publish a machine-readable list of these S3 keys. **Date iteration is the only discovery method.**

Both hosts serve the same keys:

- `https://s3.amazonaws.com/pages.pressenterpriseonline.com/content/{YYYY}/{MM}/{DD}/...`
- `https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/{YYYY}/{MM}/{DD}/...`

### Complete edition (unchanged, all 5,170 PDFs)

`PE-CompleteEdition-{YYYYMMDD}.pdf`  
`Content-Type` is `application/pdf` on 5,169 files and the literal string `pdf` on **one** file (still a real PDF; see §4).

No alternate PDF names worked (`CompleteEdition-`, `PE-{ymd}.pdf`, lowercase, `.PDF`, nearby day folders).

### Front preview — three generations

| When | Object that is actually the front page | Pixel size |
|---|---|---|
| **2012-10-12 .. 2012-10-18** (7 days) | `{YYYY-MM-DD}-0001.jpg` (no width suffix). `-300W` and `-150W` do **not** exist. | **300×550** JPEG (~86–97 KB) |
| **2012-10-19 onward** (normal days) | `{YYYY-MM-DD}-0001-300W.jpg` | **300×550** (~66–150 KB typical; median 90,317; max “normal” 231,928) |
| same era, list/thumb | `{YYYY-MM-DD}-0001-150W.jpg` | see below |

**There is no higher-res preview tier.** Probed on 2026-12-17 (and historical samples): `400W`–`4000W`, `600W`, `1200W`, `full`, `large`, `png`, `webp`, unsuffixed `.jpg`, per-page PDF. All 403 except `150W` and `300W`. Full fidelity is the complete-edition PDF, except the mislabeled large JPEGs in §4.

### What “150W” actually is

Checked all 5,163 days that have a `-300W` object.

- **2012-10-19 through at least 2013-12-01:** `150W` exists but is **82×150** (about 9–12 KB). The “150” is the **height**, not the width. Do not layout-assume 150×275 here.
- **By 2013-12-15 through today:** `150W` is **~150 px wide** (measured 150×275, also 150×277, 150×279, 150×281). Size is always small: min 9,192, median 27,274, **max 34,199 bytes**. None over 80 KB.
- **Missing `150W` on 24 days** that still have `300W` (list in §4). Not safe as the only preview.

### Inside pages

`{YYYY-MM-DD}-{page:04d}-300W.jpg` (and `-150W.jpg`, and in the first week unsuffixed `{date}-{page:04d}.jpg`).

Page count is **not fixed**:

- 2012-10-12: 30 pages (unsuffixed)
- 2023-01-01: 32 pages
- 2013-09-08: at least 35 pages
- 2026-12-17: 20 pages

Stop at the first 403. Do not assume 20.

### Per-page PDFs — one day only

`{YYYY-MM-DD}-{page:04d}.pdf` exists on **2013-09-08 only** (pages 1–35 confirmed; neighbors 09-07 and 09-09 do not have them). Sampled other dates from 2012 through 2026-12-17: no per-page PDFs. Do not build a general per-page-PDF downloader.

---

## 3. Missing-edition patterns

The Press Enterprise replica on S3 is a **7-day paper**, including Sundays, for the entire archive. There is **no weekly off-day** and **no multi-day gap**.

**5,169 / 5,181** days have both the PDF and a front preview.  
**10 days** have neither. **Zero** of those are before 2025.

| Date | Weekday | Why |
|---|---|---|
| 2025-01-01 | Wed | New Year’s Day |
| 2025-04-20 | Sun | Easter |
| 2025-07-04 | Fri | Independence Day |
| 2025-12-25 | Thu | Christmas |
| 2026-01-01 | Thu | New Year’s Day |
| 2026-01-26 | Mon | **Unexplained** (not MLK; MLK 2026-01-19 **is** on S3) |
| 2026-04-05 | Sun | Easter |
| 2026-05-25 | Mon | Memorial Day |
| 2026-07-04 | Sat | Independence Day |
| 2026-09-07 | Mon | Labor Day |

Holiday behavior changed:

- **2012-10-12 .. 2024-12-31:** every calendar day has an edition, including Christmas, New Year’s, July 4, Easter, Thanksgiving.
- **2025:** no edition on New Year’s, Easter, July 4, Christmas. Memorial Day, Labor Day, Thanksgiving, Christmas Eve **were** published.
- **2026 so far:** also no edition on Memorial Day and Labor Day, plus the one-off **2026-01-26**. Thanksgiving **2026-11-26 was published**. Christmas 2026 has not occurred yet (audit date 2026-12-18; Christmas Eve pattern through 2025 is “published”).

Re-HEAD confirmed every gap date is still 403 on PDF, `300W`, `150W`, and unsuffixed jpg.

---

## 4. Mismatches and edge cases

### PDF present, front JPG absent — 1 day

**2013-09-08** (Sun). Complete PDF **40,879,752** bytes, `application/pdf`, `Last-Modified` Sun 08 Sep 2013 07:19:48 GMT.

- `-0001-300W.jpg`, `-0001-150W.jpg`, and `-0001.jpg` are all 403.
- Pages **2 through at least 35** have normal `-300W` / `-150W` JPGs.
- That same day only: per-page PDFs, including `2013-09-08-0001.pdf` (12,770,462 bytes). Later pages’ PDFs range from ~125 KB to ~6.7 MB.

### JPG present, PDF absent — 1 day

**2023-01-01** (Sun). Front `300W` 113,178 bytes and `150W` 27,068 bytes, `Last-Modified` Sun 01 Jan 2023 18:23:00 GMT (13:23 ET — afternoon, not the normal night-before window).

- Page images **1–32** exist (`300W` and `150W`). Page 33 is 403.
- Complete PDF is 403. Alternate names and neighboring folders were 403. Per-page PDFs are 403.
- This is a real page-image edition with the stitched PDF never uploaded.

### “300W” file is not 300×550 — 23 days

Filename width is a lie on these dates. Ordinary front `300W` files are 300×550 and under ~232 KB (5,140 of them). These are not:

| Dates | Actual size | Bytes | `150W` thumb? |
|---|---|---|---|
| 2015-10-29 | **3600×6600** | 4.7 MB | no |
| 2016-06-28 | **3600×6600** | 5.6 MB | **yes, normal 150×275** |
| 2016-07-25 | **3600×6600** | 5.3 MB | **yes, normal 150×275** |
| 2017-03-30 | **3600×6600** | 5.5 MB | no |
| **2018-09-08 .. 2018-09-24** (17 days) | **3600×6600** | 4.9–7.6 MB | no |
| 2022-10-06, 2022-10-07 | **864×1584** | ~640 KB | no |

Uncompressed 3600×6600 is on the order of 90 MB. Decoding the “thumb” at full size will OOM a phone.

**21 days have no small thumb at all** (every row above except 2016-06-28 and 2016-07-25).

### `150W` missing but `300W` is a normal 300×550 — 3 days

2016-10-02, 2016-10-06, 2016-11-03. PDF exists. Use `300W`. Harmless.

### Other integrity

- **No tiny/corrupt PDFs.** Min 8,556,539 (2015-02-09), median ~18.4 MB, max 97,865,073. None under 5 MB. None with HTML/XML bodies.
- **No tiny front JPGs.** Smallest real `300W` is 66,362 bytes. None under 2 KB.
- **One odd MIME:** `2026-06-25` PDF `Content-Type: pdf` (not `application/pdf`). Body starts `%PDF-1.6`, length 17,827,881. `Last-Modified` Thu 25 Jun 2026 15:34:23 GMT (11:34 ET same day — a late rewrite). JPG that day is a normal 300×550.
- **2012-10-24** also has an unsuffixed `-0001.jpg` of **23,711** bytes that is **not** the same file as `-300W` (88,557). Ignore the unsuffixed object whenever `-300W` exists. On 2012-10-19 and 2012-10-22 the unsuffixed file is a byte-size duplicate of `-300W`.
- No 301/302. No 404s observed anywhere in the audit.

---

## 5. Release schedule (Last-Modified → America/New_York)

Window: the **60** editions **2026-10-20 .. 2026-12-18**. All 60 have both PDF and `300W`. `Last-Modified` is the **last overwrite**, not the first publish (see 2026-11-26).

### Front JPG (`-0001-300W.jpg`)

- **57/60** land the **evening before** the edition date, **21:24–23:20 ET**, median **22:13**.
- Weekday and weekend evenings are the same window (~21:30–23:20).
- **3 land on the edition date itself:**
  - 2026-10-25 Sun 00:06 ET
  - 2026-11-04 Wed 01:31 ET
  - 2026-11-26 Thu **14:04 ET** (re-upload; the PDF was already up the previous night at 21:04)

### Complete PDF

- **52/60** land the previous evening, **21:04–23:52 ET**, median **22:46**.
- **8/60** land after midnight on the edition date, **00:16–02:18 ET**:
  - Sat 2026-10-24 01:43, Sun 10-25 00:16, Sat 10-31 00:22, **Wed 11-04 01:36**, Sat 11-07 01:20, Sat 11-14 00:28, Sat 11-21 01:33, Sat 11-28 02:18
- **7 of those 8 are Saturday or Sunday.** The only weekday slip is Wed 2026-11-04.
- Weekend PDFs are the ones that miss midnight. Weekday PDFs are almost always done the night before.

### JPG vs PDF

JPG is uploaded **before** the PDF on **59/60** days. Typical lead **about 5–90 minutes**, median **19.5 minutes**. The long gaps are Saturday PDFs finishing after midnight while the JPG was already up ~22:00. The single reversal is the 2026-11-26 afternoon JPG rewrite.

**Practical window for the app:** start looking for *tomorrow’s* front image around **21:00 ET**; expect the PDF roughly **20 minutes** later. For **Saturday and Sunday** editions, do not call the PDF late until about **02:30 ET**.

---

## 6. Recommendations for the Android app

1. **Always send** `Referer: https://www.pressenterpriseonline.com/`. Treat **200 as hit** and **403 as miss**. Do not wait for 404. Do not show a generic “auth failed” on 403 unless a known-good control URL (for example yesterday) also 403s.
2. **Preview fallback order** for the front page:
   1. `{date}-0001-150W.jpg` — best list thumb when present (≤34 KB after mid-Dec 2013; **82×150**, not 150 wide, before that).
   2. `{date}-0001-300W.jpg` — usual 300×550.
   3. `{date}-0001.jpg` — **required** for **2012-10-12 .. 2012-10-18** (it is already 300×550). Skip this if step 2 returned 200 (the 2012-10-24 unsuffixed file is a junk extra).
3. **Do not trust the `300W` name.** If `Content-Length` of the `300W` object is **> ~300 KB**, it is a full page (864×1584 or 3600×6600), not a thumb. Decode with `inSampleSize` (or equivalent) so the bitmap stays near 300 px wide. This matters on **21 days that have no `150W` at all**, especially **2018-09-08 .. 2018-09-24**.
4. **There is no 600W/1200W/“full” JPEG to request.** Zoom and print should use `PE-CompleteEdition-{YYYYMMDD}.pdf`.
5. **Dark days:** through 2024, a 403 means a bug or a bad date, not a schedule. From **2025**, expect no edition on **New Year’s Day, Easter, July 4, Christmas**, and from **2026** also **Memorial Day and Labor Day**. Also hard-code or cache the one-off **2026-01-26**. Show “no edition this day,” not an error. **Do not** skip Thanksgiving. Keep Sunday enabled for the whole archive.
6. **2013-09-08:** PDF is good; front JPG is not. Still open the PDF. For a cover image, either render PDF page 1 or use page 2’s JPG and don’t label it “front.” The per-page PDF `2013-09-08-0001.pdf` exists but is a one-day quirk — don’t generalize it.
7. **2023-01-01:** build the reader from page JPEGs `0001`–`0032` (`150W`/`300W`). Do not promise a whole-edition PDF; it was never uploaded. `Last-Modified` that afternoon is consistent with a partial publish.
8. **Accept PDF bytes** when `Content-Type` is `application/pdf` **or** `pdf`, or when the body starts with `%PDF`. The only odd header is 2026-06-25 and the file is fine. No size sanity check below ~1 MB is useful; every real PDF is ≥ 8.5 MB. A floor around 1 MB is a safe “this is not a PDF” guard without false positives.
9. **Page count:** probe `{date}-{n:04d}-300W.jpg` (or unsuffixed `{date}-{n:04d}.jpg` when that is the generation in use) from 1 upward until 403. Observed range about 20–35+.
10. **Either S3 host is fine.** Cache the edition as “ready” once the JPG is 200; the PDF usually follows within half an hour, later on Saturday night (as late as ~02:18 ET).
11. **Do not scrape the website for a manifest.** Bucket listing is denied, and the site does not expose one.

---

## Method (short)

- Phase 1 probed listings, manifest names, width variants 50–4000, extensions, per-page PDFs, and the 2012-10 naming change. JPEG SOF markers were read to get real pixel sizes.
- Phase 2 HEAD-scanned every day from 2012-10-12 through 2026-12-18 (PDF + `300W`, plus unsuffixed JPG for all of 2012 and whenever `300W` was missing), saved per-year JSON, then re-HEAD’d every gap and mismatch.
- A second pass HEAD’d `150W` on all 5,163 `300W` days.
- Phase 3 converted `Last-Modified` on the last 60 PDFs and JPGs to `America/New_York`.
