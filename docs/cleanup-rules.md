# SirSay cleanup rules

SirSay Android (this repo) and SirSay Desktop (a fork of Handy, in its own repo) clean dictation the same way. This page is the rule. [cleanup-cases.json](cleanup-cases.json) holds the sentences that prove it. Change both together, then copy the change to the other app.

The rules are written for English.

## Order

1. Custom words (always).
2. Filler and stutter filter (when the filler filter setting is on).
3. Decide whether the cleanup model is needed.
4. Cleanup model (when cleanup is on and step 3 did not skip it).
5. Em dash replacement on the text about to be inserted (unless the user allows em dashes).

## 1. Custom words

| Recognition writes | SirSay writes |
|---|---|
| Circe, Cersei | SirSay |

Whole words only, any letter case. This is an exact list, not fuzzy matching, so it runs even when the filler filter is off. A person who really means Circe or Cersei gets SirSay.

The user can add their own rules ("when it hears X, write Y"). They follow the same matching, several spellings can be separated by commas, all rules apply in one pass with the longest spelling first, and a user rule wins over the built-in one.

## 2. Filler words and stutters

Always delete only these sounds: **um, uh, erm, ah, er**. A hyphenated word ("uh-huh", "uh-oh") and "ER" in capitals are kept.

Words such as "like", "so", "well", "right", "actually" or "you know" often carry meaning. The filter keeps them and the cleanup model removes them only where they add nothing.

- Punctuation that belonged to a deleted filler goes with it: "Um, hello there." becomes "Hello there." and "I think, um." becomes "I think.".
- A capitalized filler that opened a sentence passes its capital to the next word. A word whose second letter is a capital ("iPhone") is not changed.
- A message made only of fillers is kept as it is.
- A word repeated straight after itself is kept once: "I I I think" becomes "I think".
- Commas and periods away from a filler are kept. A space before a punctuation mark that stands alone is removed: "Hello ." becomes "Hello.".

## 3. Short messages

The cleanup model is skipped when all of these are true:

- Step 2 changed nothing.
- The message has at most 8 words.
- No word is repeated straight after itself.
- It does not contain "to do" (or "to-do").
- It contains none of these words:
  - Fillers: um, uh, erm, ah, er, like, know, mean
  - Self-corrections: no, actually, wait, sorry, scratch, rather, instead
  - Lists: first, firstly, second, third, list, lists, number, following, todo, todos, items
  - Croatian: ovaj, zapravo, mislim, ne, prvo, drugo

A skipped message is inserted as step 2 left it.

## 4. Cleanup model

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

The app inserts the step 2 text instead of the model's reply when the reply is empty, takes longer than 30 seconds, fails, or looks like an answer: longer than twice the input plus 40 characters, or sharing almost no words with it.

## 5. Em dashes

The setting "Allow em dashes" is off by default. While it is off, every inserted text goes through this replacement, whether it came from the model, from step 2 or from "Use mine". While it is on, the text is inserted as it is.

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
| `final` | The text after step 5, with em dashes not allowed | Exact match, in a unit test |
| `skip` | `true` if the model is skipped, after steps 1 to 3 | Exact match, in a unit test |
| `model` | The text the model should produce | Unit tests check that the input reaches the model and that the safety net accepts the target. The wording itself needs a run with a real model |

Android runs the file in `CleanupCasesTest`.
