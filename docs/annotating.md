---
title: Annotating Training Data
---

`crf annotate` builds CRF training data by hand. It walks a plain-text file one
line at a time, shows each line in an interactive terminal, and writes the
sequences you tag to an XML training file. Where Getting Started trains and runs
models in code, this is the human-in-the-loop step that produces the labeled data
those models learn from.

The point is to let a model help you tag, not to tag in your place. It fills in a
best guess for each token so you correct a few rather than label every one from
scratch. You stay the source of the labels: a model cannot build good training
data from its own guesses. So you train often, especially early, when a small
batch of fresh labels still noticeably improves the suggestions: tag a first batch
by hand, train a model on it, then annotate the next batch with that model
proposing tags for you to correct. This guide follows that loop with the same
part-of-speech example as Getting Started.

## Before you start

`crf` is a thin front end. It ships no tag set, feature extractor, or model of its own; it
discovers those components on its classpath through Java's `ServiceLoader`. It
must already be installed and on your `PATH`. How it is packaged for your project
(a launcher script, a single jar) is a build concern the `cli` module's README
covers.

`crf` fills five slots, each from the one service registered for it, or from a
built-in default where there is one:

| Slot                   | Service interface                                         | Built-in default      | You register                    |
| ---------------------- | --------------------------------------------------------- | --------------------- | ------------------------------- |
| Tag provider           | `org.coordinatekit.crf.core.TagProvider`                  | none                  | yes, required                   |
| Tokenizer              | `org.coordinatekit.crf.core.preprocessing.Tokenizer`      | `WhitespaceTokenizer` | only to override the default    |
| Full feature extractor | `org.coordinatekit.crf.core.feature.FullFeatureExtractor` | none                  | for model suggestions           |
| Key feature extractor  | `org.coordinatekit.crf.core.feature.KeyFeatureExtractor`  | none                  | only for a "key features" view  |
| Model loader           | `org.coordinatekit.crf.core.tag.CrfTaggerLoader`          | none                  | the `mallet` module provides it |

Only the tag provider is required. Without one, `crf` has no label set and will
not run. It defines the parts of speech and the starting tag, and the running
example uses the same provider Getting Started trains against:

```java
package com.example.pos;

import java.util.Set;
import org.coordinatekit.crf.core.StringTagProvider;

public final class PartOfSpeechTagProvider extends StringTagProvider {
    public PartOfSpeechTagProvider() {
        super(
            Set.of("Adjective", "Determiner", "Noun", "Preposition", "Unknown", "Verb"),
            "Unknown");
    }
}
```

Register it by naming the class in a `META-INF/services` file:

```
# src/main/resources/META-INF/services/org.coordinatekit.crf.core.TagProvider
com.example.pos.PartOfSpeechTagProvider
```

The tokenizer slot falls back to `WhitespaceTokenizer`, which splits on
whitespace. That suits the space-separated input used here, so you do not need to
register one. The full feature extractor and model loader matter once you bring in
a model, in [Tagging with a model](#tagging-with-a-model); leave them until then.

To check `crf` is installed and on your `PATH`, print the usage:

```bash
crf annotate --help
```

The component wiring is checked when you run the command for real, not on
`--help`. If no tag provider is registered, `crf annotate` stops before the
terminal opens and tells you to register one rather than running without a label
set. If more than one tag provider is on the classpath it also stops and names
the conflict, so exactly one defines your labels. Once a single tag provider is
registered, you are ready to annotate.

## A first pass: tagging from scratch

The first time through you have no model, so `crf` cannot suggest anything. Every
token starts on the tag provider's starting tag, `Unknown` in this example, and
you set the rest by hand. This is slower than correcting suggestions, but it is how
you produce the first batch of training data, the data your first model trains
on.

Start with a plain-text UTF-8 file, one sequence per line. Blank lines are
ignored:

```text
A cat sat on the mat
The dog chased a ball
The quick brown fox jumps over the lazy dog
The baker sells fresh bread
```

Run `annotate` with that file as the input and a path for the training XML as the
output:

```bash
crf annotate --input lines.txt --output pos-training.xml
```

`crf` opens an interactive screen on the first line:

```
Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
A cat sat on the mat

##  Token  Tag      Confidence
--  -----  -------  ----------
1   A      Unknown  —
2   cat    Unknown  —
3   sat    Unknown  —
4   on     Unknown  —
5   the    Unknown  —
6   mat    Unknown  —

A accept   # change tag   E edit text   S skip   U undo   X exit
>
```

The header gives the position in the input and how many sequences you have
accepted, skipped, and left, with the text of the line under it.

Each row is one token. `Tag` is the tag currently assigned. Here it reads
`Unknown` on every row, because nothing has tagged the tokens yet. `Confidence`
is the model's confidence in that tag; with no model it shows `—`. The lines
below the table list the keys the screen accepts, where `#` stands for a token
number. Type one at the `>` prompt and press enter.

To correct a token, type its number. Token 1 is `A`, a determiner, so type `1`:

```
Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
A cat sat on the mat

Token 1 of 6: A
Current tag: Unknown

##  Tag          Confidence
--  -----------  ----------
1   Adjective    —
2   Determiner   —
3   Noun         —
4   Preposition  —
5   Unknown      —
6   Verb         —

# select tag   text find tag   Ctrl-C cancel
>
```

The tag screen names the token's current tag and lists every tag your tag
provider defines. Type the number of the right one, `2` for `Determiner`, and you
return to the sequence screen with token 1 updated. While a token's tag differs
from the one it started with, its row also shows the confidence of the starting
tag, as `— (was —)`.

You can also find a tag by name, which saves reading through a long list. Type
any part of the name, in upper or lower case. Text that matches a single tag
selects it at once, so `det` chooses `Determiner`, and so does a tag's full name,
even when other names contain it. Text that matches several tags lists only
those, under the numbers they have in the full list. Typing `er` changes the
lower part of the screen to:

```
Token 1 of 6: A
Current tag: Unknown
Tags matching "er"

##  Tag         Confidence
--  ----------  ----------
2   Determiner  —
6   Verb        —

# select tag   text find tag   Enter show all   Ctrl-C cancel
>
```

Type one of the listed numbers, or different text, which searches all the tags
again. Press enter on its own to return to the full list. Text that matches no
tag also shows the full list, under a line such as `No tags match "xyz"`, and a
number that is not on the screen does nothing. Ctrl-C returns to the sequence
screen and changes nothing.

Sometimes the text itself is wrong, such as a typo or two words run together.
Press `E` on the sequence screen to edit it. The editor shows the line and puts a
copy of it at the prompt, with the cursor at its end:

```
Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
A cat sat on the mat

Edit the text

Enter apply   Ctrl-C cancel
> A cat sat on the mat
```

Change the text and press enter. `crf` splits the new text into tokens and tags
it again. The edited part is what remains between the longest common start and
end of the old and new text. A token outside that part keeps its tag, and a token
inside it starts from the model's choice, or from the starting tag when there is
no model. Changing `mat` to `rug`, for example, leaves the tags of the other five
tokens as they were. Every character is taken as typed, so `!` and `\` have no
special meaning. Ctrl-C returns to the sequence screen and changes nothing, and
so does pressing enter on unchanged text. The output holds the edited text, with
nothing to mark that it was edited.

A text that cannot be prepared, such as an empty line, leaves the editor open
with the reason and the text as you typed it:

```
Sequence 1 of 4 (0 accepted, 0 skipped, 4 left)
A cat sat on the mat

Edit the text
Not applied: The input sequence `` is invalid with the following reason: `The input string is empty`.

Enter apply   Ctrl-C cancel
>
```

Work through the rest the same way. `U` undoes your changes to tags and text,
the latest first. `S` skips the whole line: it is written as a
`<crf:SkippedSequence>` element that holds the text from the input, even after an
edit, and no tags. `annotate` does not present it again, and the `crf revisit`
command returns to it. When every token is right, the table reads:

```
##  Token  Tag          Confidence
--  -----  -----------  ----------
1   A      Determiner   — (was —)
2   cat    Noun         — (was —)
3   sat    Verb         — (was —)
4   on     Preposition  — (was —)
5   the    Determiner   — (was —)
6   mat    Noun         — (was —)
```

Make sure no token is left on `Unknown` before you accept: `crf` writes whatever
tag each token carries, so a stray `Unknown` becomes a mislabeled token in your
training data. Press `A` to accept. `crf` appends the sequence and moves to the
next line. Each acceptance is written to disk right away, so accepted work is never
held in memory. The closing `</crf:Collection>` tag is added when the file is
closed on exit, which is when the document becomes complete.

You do not have to label the whole file in one sitting. Press `X` to stop. `crf`
closes the file, writes that final tag, and says how far you got. Stopping at
the second line prints:

```
This run: 1 accepted (1 changed).
pos-training.xml is incomplete: it holds 1 of 4 sequences, and 3 are left.
Run the same command again to continue.
```

Your accepted sequence is saved:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
    <crf:Sequence><Determiner>A</Determiner><crf:Excluded> </crf:Excluded><Noun>cat</Noun><crf:Excluded> </crf:Excluded><Verb>sat</Verb><crf:Excluded> </crf:Excluded><Preposition>on</Preposition><crf:Excluded> </crf:Excluded><Determiner>the</Determiner><crf:Excluded> </crf:Excluded><Noun>mat</Noun></crf:Sequence>
</crf:Collection>
```

Each element name is a tag and its text is the token. Spaces and line breaks
inside a tag element are part of the token, so a file edited by hand must not pad
them: `<Noun> cat </Noun>` reads as the token `cat` with a space on each side.
The `<crf:Excluded>` runs hold the whitespace between tokens so the original line
can be reconstructed exactly. This is the same XML format Getting Started feeds to
the trainer.

Re-running against the same output file continues from where you stopped.

## Resuming across sessions

Run the command from the first pass again, with the same input and output:

```bash
crf annotate --input lines.txt --output pos-training.xml
```

`crf` counts the entries already in the output and continues with the next line
of the input:

```
Continuing at sequence 2 of 4.
```

`A cat sat on the mat` was accepted in the first pass, so `crf` presents
`The dog chased a ball`. Tag it, accept it, and press `X` on the third line.

The output holds one entry for each line that is done, in input order: a
`<crf:Sequence>` for an accepted line and a `<crf:SkippedSequence>` for a
skipped one. Blank lines are not counted. A line that appears twice in the input
is presented and written twice. A run that is killed keeps every entry already
written, and the next run repairs the unfinished file before it continues.

The position is a count, and `crf` does not compare text. Keep each output with
the input it came from, and do not add, remove, or reorder lines between runs,
or the run continues at the wrong line. An output that holds more entries than
the input has lines stops the run with an error. Changing the tokenizer does not
change where a run continues, but entries already written keep their old tokens,
and `crf retokenize` brings them in line.

A line that cannot be prepared, such as one that the tokenizer rejects, is
reported with a warning. It is written as skipped once a later line is prepared.
If there is none, the output stays incomplete and the next run tries the line
again.

Once the output holds every line, running the command again changes nothing:

```
pos-training.xml is already complete: it holds all 4 sequences.
```

Resuming does not depend on a model, and a model does not depend on it. They
still combine naturally: once you have tagged enough to train a model, you resume
with it, and the model pre-tags the lines you have not reached yet.

## Tagging with a model

Once you have tagged a batch by hand, train a model from it and let that model
take the first pass at what remains. Training is covered in Getting Started: it
reads your `pos-training.xml` and writes a serialized model, `pos-model.crf`. With
that file, annotation turns from data entry into review.

Loading a model needs the `mallet` module on the classpath, which provides the
model loader that reads `pos-model.crf`. Register the feature extractor you trained
with as well, so the model sees the same features it learned on. The class must
implement `org.coordinatekit.crf.core.feature.FullFeatureExtractor`:

```
# src/main/resources/META-INF/services/org.coordinatekit.crf.core.feature.FullFeatureExtractor
com.example.pos.PartOfSpeechFeatureExtractor
```

If your extractors are declared in a feature-configuration file, pass it with
`--feature-configuration` instead. It overrides any registered extractor. With
neither, `crf` still runs, but its suggestions will not match the model and are
not worth trusting.

Then point `annotate` at the model with `--model`:

```bash
crf annotate --input lines.txt --output pos-training.xml --model pos-model.crf
```

The run continues where the last one stopped, and the line now arrives
pre-tagged by the model:

```
Continuing at sequence 3 of 4.
Sequence 3 of 4 (2 accepted, 0 skipped, 2 left)
The quick brown fox jumps over the lazy dog

##  Token  Tag          Confidence
--  -----  -----------  ----------
1   The    Determiner   0.8274
2   quick  Noun         0.5485
3   brown  Adjective    0.4314
4   fox    Noun         0.7576
5   jumps  Verb         0.8850
6   over   Preposition  0.9015
7   the    Determiner   0.9230
8   lazy   Adjective    0.7318
9   dog    Noun         0.8181

Total likelihood: 0.1315

A accept   # change tag   E edit text   S skip   U undo   X exit
FA show all features
>
```

Every token carries the model's tag and its confidence, so the `Confidence`
column is no longer `—`. Rows whose confidence falls below the threshold are shown
in bold yellow, here `quick`, `brown`, `fox`, and `lazy`, to draw your eye to
the tags the model was least sure of. The threshold defaults to `0.80`; set
`--threshold` to raise or lower it. It only changes which rows are highlighted,
not the tags the model assigns. A tag that the model holds no score for, such as
one added to the tag set after the model was trained, reads `—` and counts as
`0.0`, so its row is highlighted too. `Total likelihood` is the probability the
model gives the whole sequence of tags, and `FA` shows the features behind each
token.

Read the whole sequence before accepting, because a high-confidence tag can still
be wrong. The highlights flag the model's shakiest guesses, so give those four
rows the closest look. Here `quick` is wrong: it is an `Adjective`, not a `Noun`.
Fix it with the same number-then-edit step from the first pass, then press `A`.
Correcting the model's pass is still far less work than tagging nine tokens from
scratch.

The model and resume stay independent. A model can pre-tag the very first run when
you already have one, and resuming works with no model at all.

Retrain early and often. A model helps only as much as it has learned, so in the
early rounds retrain after each small batch rather than waiting for a large one.
Frequent retraining also shows where the model is weak: tags it keeps getting
wrong, or keeps flagging at low confidence, point to parts of the label set that
need more examples. Over the rounds the loop tightens, and you correct less and
accept more.

## Reviewing labels with a model

Training data picks up wrong labels, such as a `quick` tagged `Noun`. The
`crf review` command finds the sequences where a model doubts a stored tag,
presents them for annotation again, and writes a corrected copy of the whole
file. Here `pos-batch.xml` holds a batch the model was not trained on:

```bash
crf review --input pos-batch.xml --output reviewed.xml --model pos-model.crf
```

The model is required, and the output is a different file from the input. Supply
the extractor the model was trained with, either registered as a
`FullFeatureExtractor` service as in [Tagging with a model](#tagging-with-a-model)
or declared in a file passed with `--feature-configuration`. A model loaded
without its features scores stored tags poorly and flags nearly everything.

The model tags the text of each stored sequence and gives every stored tag a
probability. A sequence is flagged when any of its stored tags scores strictly
below the threshold, `0.80` unless `--threshold` sets another: a tag scoring
`0.79` flags its sequence and one scoring `0.80` does not. A tag the model does
not know scores `0.0`. Only flagged sequences are presented. In this example
`pos-batch.xml` holds five sequences, two of them are flagged, and the first of
those, the second in the file, stores `quick` as `Noun`:

```
Sequence 2 of 5 (0 accepted, 0 skipped, 2 left)
The quick brown fox jumps over the lazy dog

##  Token  Tag          Confidence  Suggestion
--  -----  -----------  ----------  ------------------
1   The    Determiner   0.9823
2   quick  Noun         0.0180      Adjective (0.9604)
3   brown  Adjective    0.9745
4   fox    Noun         0.9851
5   jumps  Verb         0.9818
6   over   Preposition  0.9666
7   the    Determiner   0.9889
8   lazy   Adjective    0.9796
9   dog    Noun         0.9838

Total likelihood: 0.0116

A accept   # change tag   E edit text   S skip   U undo   X exit
FA show all features
>
```

The header gives the sequence's position in the file, and its counts cover the
flagged sequences only. The `Tag` column holds the stored tag, and `Confidence`
is the probability the model gives it, or `—` for a tag the model does not know.
The `Suggestion` column shows the model's own choice and its probability on rows
where it scores a tag above the stored one, and appears only when at least one row
has such a tag. Rows below the threshold are in bold yellow, here `quick`.

Correct a tag with the same number-then-edit step as before, then accept. Each
key writes something different:

| Key | What is written                                                                                            |
| --- | ---------------------------------------------------------------------------------------------------------- |
| `A` | The sequence with the text and tags on screen. Without a change to either, it is written as stored.        |
| `S` | A `<crf:SkippedSequence>` entry that holds the original text and no tags. The tags stay only in the input. |
| `X` | Nothing more. The output holds the sequences before this one.                                              |

Sequences that are not flagged are copied as stored, as are skipped entries, so
a completed review holds one entry for each entry of the input, in order. The
XML is written afresh, so its layout can differ from the input's. A sequence
that the model throws an error on is reported with a warning. It is written as
skipped once the run goes on to a sequence that it can present or pass through,
and otherwise the next run tries it again.

After accepting the sequence above and pressing `X` on the next flagged one, the
closing message says how far the output has come:

```
This run: 2 passed over, 1 accepted (1 changed).
reviewed.xml is incomplete: it holds 3 of 5 sequences, and 2 are left.
Run the same command again to continue.
```

Running the same command again continues the review:

```
Continuing at sequence 4 of 5.
```

As with `annotate`, the position is a count, so keep each output with the input
it came from. A run that was killed continues the same way.

A different model or threshold on a later run changes what is written only for
the sequences that the output does not hold yet, but it still applies to the
whole input. The header counts are worked out again, so with a higher threshold,
sequences that an earlier run passed over can become flagged and count as
accepted. Every stored sequence is also checked against the new model, and one
that it splits differently stops the run, even if the output already holds it. A
complete output does not change, so reviewing it again needs a new output file.

The model's tokenizer must split each sequence into its stored tokens, or the
stored tags cannot be scored. Every sequence is checked before anything is
written, and the first one that splits differently stops the run:

```
crf review: The model splits the stored sequence `123 Main St` into other tokens, first at token 2. Stored: `Main St`. Model: `Main`. Retokenize the file first.
```

Run `crf retokenize` first, run it until it reports that the output is complete,
and review that output. A stopped run leaves only part of the file, and a review
of it covers only that part without saying so. Retokenizing cannot restore
spacing the file never stored, so when the message says a sequence has no text
between its tokens, check how the file was produced.

The choice of model decides what the review finds. A model trained on the file
under review has learned that file's mistakes, and can give a wrong tag a high
score. A model trained on other data has not, and finds more of them.

## Recording provenance

A training file can say where its data came from in a `<crf:Provenance>` header.
The header is for people reading the file, and training ignores it.

`crf` does not write one, so add it by hand after a session. It goes directly
after the opening `<crf:Collection>` tag, ahead of every `<crf:Sequence>`.
The `retokenize`, `review`, and `revisit` commands stop with an error if they
find a header anywhere else, or a second one. They check the header when they
create their output, so a run that continues an output does not check it again:

```xml
<crf:Collection xmlns:crf="https://coordinatekit.org/schema/crf/training-data">
    <crf:Provenance>
        <crf:Source>
            <crf:Name>County open data portal, street addresses</crf:Name>
            <crf:Location>https://data.example.gov/addresses</crf:Location>
            <crf:License>CC-BY-4.0</crf:License>
            <crf:Retrieved>2026-11-02</crf:Retrieved>
        </crf:Source>
        <crf:Notes>Tagged by hand; units normalized before tagging.</crf:Notes>
    </crf:Provenance>
    <crf:Sequence>…</crf:Sequence>
</crf:Collection>
```

A file holds at most one header. It can list any number of `<crf:Source>`
elements, followed by an optional `<crf:Notes>`. Each source needs a
`<crf:Name>`. `<crf:Location>`, `<crf:License>`, and `<crf:Retrieved>` are
optional, keep that order, and `<crf:Retrieved>` is a date written as
`YYYY-MM-DD`. Escape `&` as `&amp;` and `<` as `&lt;`. Text between the header's
elements and attributes on them are errors, reported with the line and column.

All four commands keep the header. `annotate` appends after what the file
already holds. `retokenize`, `review`, and `revisit` copy the header's values
into the new file, so comments and formatting inside the header are not carried
over.

## When things go wrong

Adding a model is where most problems start. Before that, know that the
`crf annotate` command needs an interactive terminal when a line is left to tag:
launch it under CI, `nohup`, or with input piped in, and it stops before it
starts rather than running blind.

A line that holds a character XML does not allow, such as a form feed, ends the
run with an error when you accept or skip it. Earlier entries are kept. Remove
the character from that line, then run the command again.

`--model` brings three requirements. Its model loader comes from the `mallet`
module, so passing `--model` without `mallet` on the classpath stops `crf` before
the terminal opens, with a message to add it. A model also expects the feature
extractor it was trained with: load it without one and `crf` still runs but prints
a warning, and its suggestions are not trustworthy. Finally, the model has to hold
at least one of the tag provider's tags. A model trained for another task, or
before the tags were renamed, can hold none of them, and `crf` then stops before
it shows a sequence. Pass the right model, or retrain it with the current tags.

For exit codes and the full flag reference, see the `cli` module's README.

## Next steps

- [Getting Started](getting-started) trains a model from the data you annotate and
  tags new text in code.
- The `cli` module's README gives the full flag and exit-code reference for
  `annotate`, `retokenize`, `review`, and `revisit`.
- When you change tokenizers, `crf retokenize` repairs existing training data so it
  stays aligned with how new input is split. It uses the same tagging screen as
  `annotate`.
