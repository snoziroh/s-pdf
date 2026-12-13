# CFF test fonts

Fonts with CFF outlines (OpenType `OTTO`, a `CFF ` table), used only by the tests
of the CFF reader, the CFF subsetter and CIDFontType0 embedding. No render
profile declares them, so they live apart from `fixtures/corpus/fonts`.

| File | Bytes | SHA-256 |
|---|---|---|
| `Inter-Regular.otf` | 605092 | `be6d709dcb730ddaf050cbdae6fe89bd56d5d14dc66885639bbf6f06bd03521b` |
| `OFL.txt` | 4382 | `7833d51e7c4e1cb8ddd1c3a97c9d5b59088fb1125d6b84c82fe834dbdbe866e5` |

## Provenance

| Item | Value |
|---|---|
| Family | Inter, version 4.0 (Debian package `fonts-inter` 4.0+ds-1) |
| Outline format | CFF, name-keyed, 2048 units per em (FontMatrix 1/2048) |
| Source | https://github.com/rsms/inter, as packaged by Debian |

## Licence

SIL Open Font License 1.1, full text in `OFL.txt`. The file is unmodified.
`OFL.txt` must travel with the font file.
