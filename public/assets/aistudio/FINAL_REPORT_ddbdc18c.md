# PE Desk Live S3 Archive Audit — Final Summary Report
_Generated: 2026-12-18 03:30 EST_

## 1. Confirmed Archive Boundaries
- Pre-2012-10-12 daily check (`2011-01-01..2012-10-11`): 0 std hits, 0 alt-PDF hits; 2005–2010 spots: 0
- Confirmed Earliest Date (Phase 1): `2012-10-12`
- Phase 2 Range Available: `2012-10-12` .. `2026-12-18` (5181 days scanned, net_errs=0)

## 2. Newly Discovered Assets & Naming Rules
- S3 Listing: Denied; Manifest hits: []
  - `p1_150W.jpg`: 24781 bytes (150x275 JPEG) — `https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2026/12/18/2026-12-18-0001-150W.jpg`
  - `p1_300W.jpg`: 91777 bytes (300x550 JPEG) — `https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2026/12/18/2026-12-18-0001-300W.jpg`
  - `page2_300W.jpg`: 93019 bytes (300x550 JPEG) — `https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2026/12/18/2026-12-18-0002-300W.jpg`
- Oct 2012 Anomaly: first `-0001-300W.jpg` HTTP 200 = `2012-10-19`; alt preview hits = 8

## 3. Missing-Edition Patterns
- Counts: `{'both_ok': 5162, 'pdf_only': 8, 'jpg_only': 1, 'both_missing': 10}` | Holiday missing: `{"New Year's Day": 2, 'Independence Day': 2, 'Christmas Day': 1, 'Memorial Day': 1, 'Labor Day': 1}`
  - 2012: present=81, missing=0 | missing_by_dow={}
  - 2013: present=365, missing=0 | missing_by_dow={}
  - 2014: present=365, missing=0 | missing_by_dow={}
  - 2015: present=365, missing=0 | missing_by_dow={}
  - 2016: present=366, missing=0 | missing_by_dow={}
  - 2017: present=365, missing=0 | missing_by_dow={}
  - 2018: present=365, missing=0 | missing_by_dow={}
  - 2019: present=365, missing=0 | missing_by_dow={}
  - 2020: present=366, missing=0 | missing_by_dow={}
  - 2021: present=365, missing=0 | missing_by_dow={}
  - 2022: present=365, missing=0 | missing_by_dow={}
  - 2023: present=365, missing=0 | missing_by_dow={}
  - 2024: present=366, missing=0 | missing_by_dow={}
  - 2025: present=361, missing=4 | missing_by_dow={'Wed': 1, 'Sun': 1, 'Fri': 1, 'Thu': 1}
  - 2026: present=346, missing=6 | missing_by_dow={'Thu': 1, 'Mon': 3, 'Sun': 1, 'Sat': 1}

## 4. Mismatches & Integrity Edge Cases
- PDF-only ranges: `[{'start': '2012-10-12', 'end': '2012-10-18', 'days': 7}, {'start': '2013-09-08', 'end': '2013-09-08', 'days': 1}]` | JPG-only (1): `[{'date': '2023-01-01', 'alt_pdf_hits': []}]`
- Anomalies (<50KB PDF, <2KB JPG, wrong MIME, 3xx): 0 -> `[]`
- Duplicate ETags: `{'pdf_duplicate_count': 0, 'pdf_samples': [], 'jpg_duplicate_count': 6, 'jpg_samples': [('8c9e9d51bad447f414a77e6b6e3da18a', ['2022-12-24', '2022-12-25']), ('b589b155f83c1c69783c5440863da881', ['2022-12-31', '2023-01-01']), ('1b0f14d8b1d9ff7bfcb5e201db753fcc', ['2023-12-24', '2023-12-25']), ('9a0a1a20c7bade3ed7384ab103c1482d', ['2023-12-31', '2024-01-01']), ('178a155fd38fde605141c4b0b8ae3af5', ['2024-03-30', '2024-03-31']), ('e445a01ba1c397b6e2b1487db240e9db', ['2024-12-24', '2024-12-25'])]}` | Content-Types: `{'pdf': {'application/pdf': 5169, 'pdf': 1}, 'jpg_300W': {'image/jpeg': 5163}}`

## 5. Release Schedule (America/New_York)
- **pdf:** earliest=`21:05 ET (prev day)`, p10=`22:06 ET (prev day)`, median=`22:54 ET (prev day)`, p90=`00:22 ET (same day)`, latest=`02:18 ET (same day)` (outliers=0)
  - Weekday (Mon-Fri) (n=44): earliest=`21:05 ET (prev day)`, median=`22:37 ET (prev day)`, latest=`01:36 ET (same day)`
  - Sunday (n=8): earliest=`22:30 ET (prev day)`, median=`23:11 ET (prev day)`, latest=`00:16 ET (same day)`
  - Saturday (n=8): earliest=`23:29 ET (prev day)`, median=`00:55 ET (same day)`, latest=`02:18 ET (same day)`
- **jpg_300W:** earliest=`21:24 ET (prev day)`, p10=`21:56 ET (prev day)`, median=`22:18 ET (prev day)`, p90=`23:15 ET (prev day)`, latest=`14:04 ET (same day)` (outliers=0)
  - Weekday (Mon-Fri) (n=44): earliest=`21:28 ET (prev day)`, median=`22:17 ET (prev day)`, latest=`14:04 ET (same day)`
  - Sunday (n=8): earliest=`21:24 ET (prev day)`, median=`22:21 ET (prev day)`, latest=`00:06 ET (same day)`
  - Saturday (n=8): earliest=`21:59 ET (prev day)`, median=`22:22 ET (prev day)`, latest=`23:15 ET (prev day)`
- JPG minus PDF delta (min): `{'count': 60, 'min': -259.28, 'median': -20.36, 'max': 1019.18}`
