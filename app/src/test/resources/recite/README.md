# What the listener reported of real recitations

Test data for `ReciteReplayTest`: what Tilawa v6 (`dev.tilawa:tilawa-android` 3.0.0, the same engine run on a PC) reported
when recitations of known content were played to it, as the app has it listen (`ReciteViewModel.POLICY`). Words, times and
loudness only: there is no sound here and no way back to it. Made in December 2026. `closing` alone was heard without
`confirmOmission`, which was added to that policy later.

| File | Recitations |
|---|---|
| `whole-surahs` | Qaf, al-Hashr and an-Naba by four well-known reciters (al-Minshawi, as-Sudais, ash-Shuraym, ash-Shatri), 77 minutes without a fault |
| `short-sessions` | 180 passages of two or three verses cut from those. 96 with one planted fault: another word (`wrong`), one that sounds somewhat like the word due (`similar`), one word left out (`omit`), three (`omit3`), a verse (`skip`), a word too many (`added`). 72 without: as recited (`clean`), words said over (`again`), begun again (`restart`), a pause to think (`think`). 12 where the reader corrects a wrong word at once (`fixed`). Half as in the studio, half with the sound of a room |
| `closing` | 23 stops after a verse with «صدق الله العظيم», in the reciter's own voice or an ordinary speaking one |
| `last-words` | 24 verses of Yasin and al-Mulk by the same four reciters, each with its last word as recited (`good`), left out (`omit`) or replaced by another verse's last word unlike it (`wrong`), after which the reader goes on into the next verse (`-on`) or stops for 4 seconds (`-stop`) |
| `words` | How many words each verse has: a line for each surah |

Each recitation begins with a line `# id kind condition fault fault-ms from seconds`: the word where the fault is (`-` for
none) and when, and the word it begins with. For a closing, the verse not begun and when the closing words are said. Then, in
the order they came:

- `P from to off [withdrawn]`: the listener has the reader at the words `from` to `to` (surah:verse:word), and `off` is how much of what it heard does not fit them;
- `D id class word state due expected heard`: its checker suspects, confirms or drops a mistake;
- `T a b c …`: so many tenths of a second with nothing reported, each as loud as that (`P` and `D` belong to the tenth after them);
- `E`: the recitation has ended.

A new version of the listener needs new logs: these only tell how the app's own rules do on what this one reported.
