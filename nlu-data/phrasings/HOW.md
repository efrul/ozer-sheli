# Writing Hebrew requests for a phone assistant

For an AI tool or a person that writes requests for the learned layer (docs/nlu/learned-layer.md).

The assistant (offline, Android, Hebrew) has actions. A small classifier on the phone learns, from requests, which action
was asked for. Then it is tested on requests that real people typed. Written examples are usually too neat: they use the
obvious verb and the name of the action. People do not.

## Fifty people ask (`asked.tsv`)

Write new requests this way: it gave the most ([README](README.md)). You get, for each action: its id, title, description,
values, the examples that it already has, and the neighbouring actions.

For each action write 50 requests, as if 50 different people each asked once, in their own words. If an action is so narrow
that you start repeating yourself, stop earlier.

Before each request, imagine one person and one moment, and write what that person says: a teenager, a grandmother, a
driver, someone cooking, a new immigrant, a lawyer, a tired parent, a student, someone who thinks aloud, someone who is
polite to machines, someone who barks one word. Do not write down who it is.

First read some 150 requests of real people for other actions (`massive.tsv`): how long and how short they are, how they
start, what they leave out, how they circle around, the odd wording, the questions, the reasons they give. Yours should look
as if they came from the same people.

What makes the difference:

- Other words for the same wish. People say what they want to know or to happen, not the name of the action: for the
  weather, "צריך מעיל היום?"; for an alarm, "אל תתני לי לישון אחרי שבע".
- Other things to ask about. Vary the subject widely (places, people, hours, lines, dates, work, family, trips, holidays),
  and the values. The obvious subjects only a few times.
- Different shapes: questions (מה, מתי, האם, איפה, כמה, יש לי, אפשר, אתה יכול), commands, wishes, statements of a problem,
  half sentences, a single noun, two sentences with the reason first.
- Different addressing: masculine, feminine, plural, none at all.
- Roughly a third with 1 to 4 words, a third with 5 to 8, a third longer. Some without punctuation, a few with typing
  mistakes.

A value that is marked required has to be said in most of the requests, but not in all of them. No two that differ only in
a value, a gender or an opening word.

One request in a line: the id of the action, a tab, the request.

## Forty-two wordings (`tools.jsonl`)

How the first file was written. For every action, 42 new requests, in this mix:

- 20 short ones, 1 to 4 words, as typed or barked at a phone: the thing alone ("פקקים"), a verb and the thing ("תראי
  פקקים"), a value ("תור לספר מחר"). Many without a verb ("בהירות מקסימום"), and 2 with a typing mistake or a missing
  space ("חפשבגוגל").
- 9 everyday commands. Mix who is addressed: masculine (תדליק), feminine (תדליקי), plural (תדליקו), imperative (הדלק),
  infinitive (להדליק). Use different verbs for the same thing, also slang verbs.
- 6 indirect: a wish, a need, a polite or roundabout question ("אני רוצה ש…", "בא לי…", "יש מצב ש…", "אפשר…", "אני חייב…").
- 4 that describe the situation or the goal and do not name the action ("חשוך פה" for the torch), when it is still clear
  that this action is what is wanted.
- 3 as speech recognition writes them: no punctuation, numbers in words, a small hearing or spelling mistake.

Its lines also mark the words of each value, exactly as said and without a joining letter (ל, ב, ה, מ) that is not part of
it. Values of a fixed list (`enum`) are not marked. People often leave some out, and so should you:

```json
{"tool": "reminders.create", "text": "תזכירי לי מחר בערב להחזיר את הספר לספרייה", "values": {"when": "מחר בערב", "text": "להחזיר את הספר לספרייה"}}
{"tool": "lists.add", "text": "חסר לנו נייר טואלט", "values": {"items": "נייר טואלט"}}
```

## Requests that no action fits

`none.txt` holds what the assistant cannot serve at all: small talk, half sentences that were not meant for it, and things
that only another service does ("order me a taxi", "turn on the boiler"). A general question is not one of them ("how do I
get wine out of a shirt", "how high is Everest"): a web search answers it, so it belongs to `web.search`. Before you write a
line there, ask of each action whether a person would be content with it.

## Rules for all of them

- Do not open `nlu-data/benchmark/` and do not search the web: the test requests are there, and seeing them spoils the test.
- A request must fit this action and not a neighbouring one. If you hesitate, leave it out. Do not repeat the examples that
  the action already has. For a narrow action write fewer; do not pad.
- Write the lines yourself, from your own knowledge of how people talk. Do not generate them with a script, templates or
  word lists.
- Names, places, songs, dishes, tasks, hours and amounts are everyday and varied. No names of real private people, and phone
  numbers end in 1234567.
