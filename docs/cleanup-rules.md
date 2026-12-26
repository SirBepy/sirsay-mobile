# SirSay cleanup rules

SirSay Mobile (this repo) and SirSay Desktop (a fork of Handy, in its own repo) clean dictation the same way. This page is the rule. [cleanup-cases.json](cleanup-cases.json) holds the sentences that prove it. Change both together, then copy the change to the other app.

The rules are written for English.

## Order

1. Glossary (always).
2. Filler and stutter filter (when the filler filter setting is on).
3. Spelled corrections (always).
4. Decide whether the cleanup model is needed.
5. Cleanup model (when cleanup is on and step 4 did not skip it), then the glossary again on its reply.
6. Spoken numbers written as digits, on the text about to be inserted.
7. Em dash replacement on the text about to be inserted (unless the user allows em dashes).

Steps 6 and 7 also run on "Use mine". Step 6 never runs on text for a password box.

## 1. Glossary

The glossary is the user's list of names and terms. It replaces the old custom words list: each old "when it hears X, write Y" rule became an entry. The built-in rule (Circe, Cersei become SirSay) is applied after the user's entries, so a user entry wins a tie.

**Entry.** `write` is the spelling to use, `heard` lists the spellings recognition produces for it (can be empty), `source` is `learned` (added by SirSay from a fix) or `manual` (typed by the user). `write` is unique, ignoring letter case, and at most 80 characters. `heard` is trimmed, de-duplicated ignoring case, and never holds the `write` spelling itself.

**Replacing.** Whole words only, any letter case, and a plural `s` or `'s` after the heard spelling stays after the new one ("Cerseis" becomes "SirSays"). A heard spelling of several words matches across any run of spaces. All entries apply in one pass with the longest heard spelling first, and replaced text is never scanned again, so applying twice gives the same text. It is an exact list, not fuzzy matching, so it runs even when the filler filter is off.

**Where it applies.** Twice: on the recognized text before step 2, and again on the cleanup model's reply, because the model can respell a name back. A reply that looks like an answer is discarded and the text before the model is used.

**Names line.** The cleanup prompt can carry up to 15 glossary names ("Names and terms the speaker uses, spell them exactly like this when they come up: A, B."), entries with heard spellings first, newest first. It is only a hint to the model, the replacing above is what is guaranteed. It costs prompt tokens on every model call, so keep it only while the stop-to-insert wait stays about the same (measured on the Flip4, see below).

### Learning from a fix

When the user edits a finished dictation (History Edit, or the Fix button on the card), the old and the new text are compared word by word. Each changed stretch of 1 to 3 words on the old side becomes a candidate rule "heard old, write new".

A candidate is dropped when:

- Either spelling is longer than 3 words or 40 characters, has no letter, or the two differ only in letter case or punctuation at the edges.
- The two spellings are the same word apart from a plural `s` or `'s` ending they both carry. The shared ending is cut first and the rest is learned ("Cersei's" to "SirSay's" learns Cersei to SirSay).
- The heard words are all common words ("the", "their", "a", "lot") and either it is a single word ("their" to "there"), or the new spelling does not look like a name, meaning no capital or digit after its first letter ("a lot" to "alot"). "side say" to "SirSay" is kept.
- The pair is on the blocklist, or the heard spelling already has a rule.
- It is only an insertion or a deletion, or the changed middle of the edit is so large that the word diff would be slow (over 250,000 word pairs).

A learned rule is added silently, with `source` learned, and the screen offers **Undo**. If an entry for the new spelling exists, the heard spelling joins it and its source stays. Undo removes what the edit added and puts the pair on the blocklist.

**Blocklist.** `blocked` holds `{heard, write}` pairs that are never learned again. A pair joins it on Undo, when a learned entry is deleted (one pair for each of its heard spellings), and when a heard spelling is removed from a learned entry. Deleting a manual entry blocks nothing.

**Spoken corrections.** A spelled correction (section 3) also teaches the glossary: the word it replaced is the heard spelling and the spelled word the write, through the same filters. It is not learned from test audio, in a password field, or when the user chose "Use mine".

### Stored shape

One file, `glossary.json`, the same on both apps so it can be synced later:

```json
{
  "version": 1,
  "entries": [{ "write": "SirSay", "heard": ["Cersei"], "source": "learned" }],
  "blocked": [{ "heard": "foo", "write": "Bar" }]
}
```

A reader accepts a missing `heard`, `source` (manual), `blocked` and `version`, and ignores keys it does not know. A file that cannot be read is kept as `glossary.json.bad` and a new one starts. Mobile only: the first launch after this change reads the old words setting once, merges it into the file (same `write` joins its heard spellings), and then removes the setting.

## 2. Filler words and stutters

Always delete only these sounds: **um, uh, erm, ah, er**. A hyphenated word ("uh-huh", "uh-oh") and "ER" in capitals are kept.

Words such as "like", "so", "well", "right", "actually" or "you know" often carry meaning. The filter keeps them and the cleanup model removes them only where they add nothing.

- Punctuation that belonged to a deleted filler goes with it: "Um, hello there." becomes "Hello there." and "I think, um." becomes "I think.".
- A capitalized filler that opened a sentence passes its capital to the next word. A word whose second letter is a capital ("iPhone") is not changed.
- A message made only of fillers is kept as it is.
- A word repeated straight after itself is kept once: "I I I think" becomes "I think".
- Commas and periods away from a filler are kept. A space before a punctuation mark that stands alone is removed: "Hello ." becomes "Hello.".

## 3. Spelled corrections

The speaker can fix a misheard word by spelling it: "I talked to Tao. The actual word is T-H-E-O." becomes "I talked to Theo.". Every occurrence of the wrong word is replaced and the correction is removed. This is done in code: in a trial on 2026-12-08 the cleanup model left every correction in the text.

**Letters.** At least three, separated by spaces, hyphens, commas or periods ("T-H-E-O", "C A I T", "K, Y, A"), or one word of capitals ("VERCEL"). They must end the sentence.

**Phrasings**, at the start of a sentence or after a comma:

- "the actual (correct, right) word (name, spelling) is ...", "the word (name) is ..."
- "spell that ...", "spell it ..."
- "spelled ...", "Katelyn is spelled (written) ...", "her name is spelled ...", "that's spelled ...", "spelled with an H, ..."
- "Marc with a K, ...", "not Brian, Bryan, ..."
- "it's ...", "it is ...", "that should be ...". These are ordinary phrases, so with one word of capitals ("It's CPU.") they change a single word only after a complaint.

A complaint in front of it ("Oh, I see that you got this word wrong.", "No, that's wrong,") is removed with it.

**Which word is wrong.** The one named in the phrasing, else the word in the message closest in spelling to the spelled one. Common words ("the", "that") never count, and a word that is only half alike must be capitalized, like a name. When no word is close enough, nothing is changed, so talk about spelling is left alone. When the spelled word is already there, only the correction is removed.

The replacement takes the capital letters of the word it replaces, so casing like "iPhone" cannot be spelled.

**Limits.** Recognition must write the letters as letters. It sometimes turns them into a word ("J-O-H-A-N-N-A" came out as "johan" and "John A"), and then nothing is changed. A misheard word that looks nothing like the spelled one, is not found, and one split in two is found only when the two halves together are close ("super base" for Supabase). "Use mine" inserts the words as spoken, correction included.

## 4. Short messages

The cleanup model is skipped when all of these are true:

- Step 2 changed nothing.
- The message has at most 8 words.
- No word is repeated straight after itself.
- It does not contain "to do" (or "to-do").
- It contains none of these words:
  - Fillers: um, uh, erm, ah, er, like, know, mean
  - Self-corrections: no, actually, wait, sorry, scratch, rather, instead
  - Spelling: spell, spelled, wrong, correction
  - Lists: first, firstly, second, third, list, lists, number, following, todo, todos, items
  - Croatian: ovaj, zapravo, mislim, ne, prvo, drugo

A skipped message is inserted as step 3 left it.

## 5. Cleanup model

The model must:

- Fix punctuation and capitalization.
- Remove stutters and the fillers that add no meaning.
- **Self-corrections:** when the speaker corrects themselves ("4, no, 5"), keep only the final version.
- **Numbered lists:** when the speaker numbers items (first, second, third, or number one), write a numbered list.
- **Announced lists:** when the speaker announces a list (shopping list, to-do list, things to do, the following), put the announcement on its own line ending with a colon and each item on its own line starting with "- ".
- Otherwise keep sentences as sentences, even when they mention several things.
- Keep all other content and meaning. No summarizing, translating or added words.
- Never answer the transcript. Questions and greetings stay questions and greetings.
- Return already clean text unchanged.
- Write no em dashes or spaced en dashes (this line is left out of the prompt when the user allows em dashes).

The system prompt and its examples are in `android/app/src/main/java/com/github/gafiatulin/parakeetflow/llm/PromptBuilder.kt`. The transcript is sent inside `<transcript>` tags.

### Safety net

The app inserts the step 3 text instead of the model's reply when the reply is empty, takes longer than 30 seconds, fails, or looks like an answer: longer than twice the input plus 40 characters, or sharing almost no words with it.

## 6. Numbers

Numbers said as words are written as digits. This is done in code, after the model, so it holds whether the model ran, was skipped, timed out, or the user chose "Use mine". The model's prompt does not ask for it. Mobile: `core/util/SpokenNumbers.kt`, cases in `SpokenNumbersTest`.

| Said | Written |
|---|---|
| Ten and more: "twenty five", "one hundred and two", "twelve thousand" | 25, 102, 12,000 (a comma from 10,000) |
| "two million", "one point five million" | 2 million, 1.5 million |
| A time: an hour of one to twelve and its minutes, "three thirty", "five oh five", "ten forty five pm" | 3:30, 5:05, 10:45 pm |
| A year: eighteen, nineteen or twenty and two digits, "nineteen eighty four", "twenty twenty five", "nineteen oh five" | 1984, 2025, 1905 |
| "two thousand and five", "nineteen hundred" | 2005, 1900 |
| Money and percent: "twenty five dollars", "five dollars and fifty cents", "twenty euros", "fifty percent" | $25, $5.50, €20, 50% |
| Decimals: "three point one four" | 3.14 |
| Ordinals made of two or more words, or one of ten and up after "the" or a month: "the twenty first", "May twenty fifth", "the eleventh" | 21st, 25th, 11th |
| Three or more single digits in a row: "nine one one", "four two seven nine" | 911, 4279 |
| "twenty four seven" | 24/7 |

The money and percent forms are also applied to digits the recognizer wrote itself ("25 dollars" becomes "$25").

**What stays words.** A single number below ten ("two cats", "one of the", "no one", "two or three"), unless a measure follows it ("five km", "five dollars", "five percent", "five pm") or a label comes before it ("page five", "version two"). "Number" and "figure" are not labels, since "my number one fan" and "figure one out" are words. "A hundred" and "a thousand" alone ("a hundred times"). Single-word ordinals below ten ("first", "the third"), and "a tenth" (a fraction). Plurals ("hundreds", "the nineteen nineties"). Numbers split by punctuation stay apart ("five, six, seven"). A number word glued to a word by a hyphen keeps its form below ten ("a five-year plan").

**Not a time.** Before a measure or a duration ("two fifteen minute breaks" gives "two 15 minute breaks"). A hyphen counts too ("two fifteen-minute breaks" gives "two 15-minute breaks", "three twenty-dollar bills" gives "three 20-dollar bills"). "Second" after a number is a unit, not an ordinal, unless "the" or a month comes before the number or "of" after it ("a thirty second clip" gives "a 30 second clip", "the twenty second of May" gives "the 22nd of May", "May twenty second" gives "May 22nd").

**Not a year.** A year is not read straight after another number word, so a list said without pauses stays a list ("ten twenty thirty" gives "10 20 30").

**Snippets.** A snippet trigger with a number word also matches it written as digits ("room twenty" matches "room 20").

**Limits.** Prices said like times ("two fifty") come out as times (2:50). The stutter filter (step 2) keeps a word repeated straight after itself once, so "five five five" reaches this step as "five". Pounds stay "pounds", since the word is also a weight.

## 7. Em dashes

The setting "Allow em dashes" is off by default. While it is off, every inserted text goes through this replacement, whether it came from the model, from step 3 or from "Use mine". While it is on, the text is inserted as it is.

An en dash counts only when it has a space (or a line end) on both sides. Between two numbers it counts either way.

| Where the dash is | Result |
|---|---|
| Between numbers: "5 to 10" written with a dash | "5-10" |
| At the start of a line | "- " (a bullet) |
| At the end of a line or before a closing quote or bracket (cut-off speech) | a hyphen |
| Right after an opening quote or bracket | removed |
| Next to a punctuation mark | removed |
| Anywhere else | ", " |

An en dash joining two words ("London to Paris" written without spaces) and ordinary hyphens are kept.

## The cases file

Each case has an `id`, a `check`, an `input` and an `expected` value.

| `check` | What `expected` is | How to test it |
|---|---|---|
| `text` | The text after steps 1 and 2 | Exact match, in a unit test |
| `spelled` | The text after step 3, given the input | Exact match, in a unit test |
| `final` | The text after step 7 (the em dash replacement), with em dashes not allowed | Exact match, in a unit test |
| `skip` | `true` if the model is skipped, after steps 1 to 4 | Exact match, in a unit test |
| `model` | The text the model should produce | Unit tests check that the input reaches the model and that the safety net accepts the target. The wording itself needs a run with a real model |

Android runs the file in `CleanupCasesTest`.
