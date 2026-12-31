# CLI

The `crf` command-line tool: a [picocli](https://picocli.info) front end hosting
the interactive `annotate`, `retokenize`, `review`, and `revisit` flows. It
discovers your tag provider, tokenizer, and feature extractors through
`ServiceLoader` and assembles the tool around them, so there is no `main` to
write. The distribution bundles the `mallet` model loader, so `--model` reads
MALLET models out of the box; you supply the task-specific pieces.

## Getting the tool

`cli` builds the `crf` distribution rather than a published library. Run
`./gradlew :cli:installDist` and you get a self-contained `crf` under
`cli/build/install/crf`, with `core`, `annotator`, and the `mallet` model loader
(and its dependencies) already on the classpath. `./gradlew :cli:distZip` packages
the same tree as a zip.

The distribution ships everything except the task-specific components, which are
yours to supply: at minimum a tag provider, and usually a feature extractor.
Register them as services in a jar and drop it in the distribution's `ext/`
directory, which is on the `crf` classpath (see [Registering your
components](#registering-your-components)).

The underlying `annotator` module stays a plain published library, so you can
embed the `annotate`, `retokenize`, `review`, and `revisit` flows directly if the
`crf` command doesn't fit. This module is only the command-line wiring.

## Registering your components

`crf` resolves five slots through `ServiceLoader`, each as
`explicit > a single registered service > a built-in default`:

| Slot                   | Service interface                                         | Default                       | Needed when                |
| ---------------------- | --------------------------------------------------------- | ----------------------------- | -------------------------- |
| Tag provider           | `org.coordinatekit.crf.core.TagProvider`                  | none (required)               | always                     |
| Tokenizer              | `org.coordinatekit.crf.core.preprocessing.Tokenizer`      | `WhitespaceTokenizer`         | always                     |
| Full feature extractor | `org.coordinatekit.crf.core.feature.FullFeatureExtractor` | none (tags without features)  | recommended with `--model` |
| Key feature extractor  | `org.coordinatekit.crf.core.feature.KeyFeatureExtractor`  | none (no "key features" view) | optional                   |
| Model loader           | `org.coordinatekit.crf.core.tag.CrfTaggerLoader`          | `mallet` (bundled)            | overriding the bundled one |

The full feature extractor is the one your model was trained with: it drives the
tagger and the verbose "all features" view. The key feature extractor backs the
simpler "key features" view, which is absent when you don't register one.

Only the tag provider is required, and it stays yours to supply even with `mallet`
bundled: a tag provider defines the task's label space, so it is task-specific in a
way the model loader is not. Register one by adding a `META-INF/services` file that
names your implementation:

```
# src/main/resources/META-INF/services/org.coordinatekit.crf.core.TagProvider
com.example.MyTagProvider
```

For model-assisted suggestions, register a full feature extractor too — the one
your model was trained with. The `mallet` model loader is already bundled, so
`--model` reads MALLET models without any extra setup:

```
# src/main/resources/META-INF/services/org.coordinatekit.crf.core.feature.FullFeatureExtractor
com.example.MyFullFeatureExtractor
```

Optionally register a key feature extractor the same way to give the "key
features" view a simpler, easier-to-read feature set; without one there is no
such view:

```
# src/main/resources/META-INF/services/org.coordinatekit.crf.core.feature.KeyFeatureExtractor
com.example.MyKeyFeatureExtractor
```

The named class must implement the marker interface it is registered under:
`FullFeatureExtractor` for a full extractor, `KeyFeatureExtractor` for a key
one. Implementing only the base `FeatureExtractor` is not enough. `ServiceLoader`
matches on the exact interface and rejects a class that is not assignable to it with
a `ServiceConfigurationError` at load time.

With no tag provider on the classpath, the command fails fast with guidance
rather than producing garbage. If any slot has more than one registered service
it also fails, naming the conflict; leave exactly one or supply it explicitly. A
model loaded without a matching `FullFeatureExtractor` still runs, but prints a
warning — a model's suggestions are only meaningful with the extractor it was
trained on.

## Choosing a model loader

The bundled `mallet` loader reads MALLET models and is the only loader on the
classpath by default, so `--model` works with no further setup. To use a different
format, register another `CrfTaggerLoader` by dropping its jar in the
distribution's `ext/` directory. Once more than one loader is present, pick one
with `--tagger-loader <name>`, where the name is the loader's `name()` (`mallet`
for the bundled one). An unknown name fails fast and lists the names that are
available. With a single loader on the classpath the flag is unnecessary.

## Subcommands

All four subcommands resolve the same services, open an interactive terminal,
and walk you through tagging one sequence at a time. They differ in purpose:
`annotate` builds new training data from raw text, `retokenize` repairs existing
training data after a tokenizer change, `review` corrects the labels a model
doubts, and `revisit` returns to the sequences that were skipped.

### `annotate`

Walks a plain-text input file line-by-line, presents each sequence for tagging,
and writes the results to an XML training-data file. Blank lines are ignored.
With `--model`, a trained model pre-tags each sequence and highlights
low-confidence tokens so you correct rather than tag from scratch.

On each sequence, `A` writes it with the tags on screen, and `S` writes it as
skipped, a `<crf:SkippedSequence>` element that holds its text and no tags. The
`revisit` command returns to skipped sequences. A line that cannot be prepared,
such as one that the tokenizer rejects, is reported with a warning. It is written
as skipped once a later line is prepared. If there is none, the output stays
incomplete and the next run tries the line again.

Running the same command again continues a run that you stopped with `X` or that
was killed. The command continues by counting the entries in the output, so keep
each output with the input it came from, and do not add, remove, or reorder lines
in that input between runs. The output is incomplete until the closing message
says otherwise. An input with no sequences, or an output that is already
complete, ends the run with a message and needs no terminal.

```bash
crf annotate --input lines.txt --output labeled.xml
crf annotate --input lines.txt --output labeled.xml --model pos.crf
```

| Flag                      | Required | Default  | Notes                                                                                   |
| ------------------------- | -------- | -------- | --------------------------------------------------------------------------------------- |
| `--input`, `-i`           | yes      | —        | Plain-text UTF-8 input file, one sequence per line.                                     |
| `--output`, `-o`          | yes      | —        | XML output, a different file from the input. An existing output is continued.           |
| `--model`, `-m`           | no       | none     | Path to a serialized model. Without it, the sequences are tagged without suggestions.   |
| `--feature-configuration` | no       | none     | Feature-configuration file that declares the extractors, overriding any registered one. |
| `--tagger-loader`         | no       | `mallet` | Model loader to select when more than one is on the classpath.                          |
| `--threshold`, `-t`       | no       | `0.80`   | Confidence below which tokens are highlighted. Must be in `[0.0, 1.0]`.                 |
| `--help`, `-h`            | —        | —        | Print the usage banner and exit.                                                        |
| `--version`, `-V`         | —        | —        | Print the version and exit.                                                             |

See [`annotator/README.md`](../annotator/README.md) for the per-sequence key
bindings and the resume behavior.

### `retokenize`

Walks an XML training-data file and presents the tagged sequences that the
currently registered tokenizer now splits differently. Use it after you change
tokenizers so old training data stays aligned with how new input is split. The
output holds every sequence of the input in its original position: sequences
that are still split as stored, and skipped ones, pass through as read. A
`crf:Provenance` header is carried over, though comments and formatting inside
the file are not. The command stops before writing if the header is not the
first element inside the root, or if there is more than one.

On each sequence, `A` writes the text and tags on screen, split into the new
tokens. `S` writes it as skipped, a `<crf:SkippedSequence>` element that holds
the text from the input and no tags, so the stored tags are dropped from the
output and remain only in the input. A sequence that cannot be prepared, such as
one that the tokenizer rejects or whose text it does not keep unchanged, is
reported with a warning. It is written as skipped once the run goes on to a
sequence that it can present or pass through. If there is none, the output stays
incomplete and the next run tries the sequence again.

Running the same command again continues a run that you stopped with `X` or that
was killed. The command continues by counting the entries in the output, so keep
each output with the input it came from, and do not add or remove sequences in
that input or change the tokenizer between runs. The output is incomplete until
the closing message says otherwise. If you change the tokenizer again after a run
has finished, pass the finished output as the input and name a new output file.

```bash
crf retokenize --input labeled.xml --output retokenized.xml
crf retokenize --input labeled.xml --output retokenized.xml --model pos.crf
```

| Flag                      | Required | Default  | Notes                                                                                   |
| ------------------------- | -------- | -------- | --------------------------------------------------------------------------------------- |
| `--input`, `-i`           | yes      | —        | XML training-data file to bring in line with the tokenizer.                             |
| `--output`, `-o`          | yes      | —        | XML output, a different file from the input. An existing output is continued.           |
| `--model`, `-m`           | no       | none     | Path to a serialized model. Without it, the sequences are tagged without suggestions.   |
| `--feature-configuration` | no       | none     | Feature-configuration file that declares the extractors, overriding any registered one. |
| `--tagger-loader`         | no       | `mallet` | Model loader to select when more than one is on the classpath.                          |
| `--threshold`, `-t`       | no       | `0.80`   | Confidence below which tokens are highlighted. Must be in `[0.0, 1.0]`.                 |
| `--help`, `-h`            | —        | —        | Print the usage banner and exit.                                                        |
| `--version`, `-V`         | —        | —        | Print the version and exit.                                                             |

The interactive prompt is the same one `annotate` uses; run `crf retokenize
--help` for the authoritative flag list.

### `review`

Walks an existing XML training-data file, scores each stored tag with a model,
and presents the sequences in which any tag scores below the threshold. The
output holds every entry of the input in its original position: sequences that
are not presented, and skipped ones, pass through as read. A `crf:Provenance`
header is carried over as it is for `retokenize`.

On each sequence, `A` writes it with the text and tags on screen. `S` writes it
as skipped with the text from the input, so its stored tags are dropped from the
output and remain only in the input. A sequence that the model throws an error
on is reported with a warning. It is written as skipped once the run goes on to
a sequence that it can present or pass through, and otherwise the next run tries
it again. The model must split every stored sequence into its stored tokens, and
one that it splits differently stops the run before anything is written.

Running the same command again continues a run that you stopped with `X` or that
was killed. The command continues by counting the entries in the output, so keep
each output with the input it came from, and do not add or remove sequences in
that input between runs. A finished output does not change, so reviewing again
with another threshold needs a new output file. Pass the finished output as the
input to keep its corrections.

```bash
crf review --input labeled.xml --output reviewed.xml --model pos.crf
crf review --input reviewed.xml --output rereviewed.xml --model pos.crf --threshold 0.9
```

| Flag                      | Required | Default  | Notes                                                                                   |
| ------------------------- | -------- | -------- | --------------------------------------------------------------------------------------- |
| `--input`, `-i`           | yes      | —        | XML training-data file to review.                                                       |
| `--output`, `-o`          | yes      | —        | XML output, a different file from the input. An existing output is continued.           |
| `--model`, `-m`           | yes      | —        | Path to the serialized model that scores the stored tags.                               |
| `--threshold`, `-t`       | no       | `0.80`   | Score below which a tag is highlighted and flags its sequence. In `[0.0, 1.0]`.         |
| `--feature-configuration` | no       | none     | Feature-configuration file that declares the extractors, overriding any registered one. |
| `--tagger-loader`         | no       | `mallet` | Model loader to select when more than one is on the classpath.                          |
| `--help`, `-h`            | —        | —        | Print the usage banner and exit.                                                        |
| `--version`, `-V`         | —        | —        | Print the version and exit.                                                             |

[The annotating guide](../docs/annotating.md#reviewing-labels-with-a-model)
covers the screen, what each key writes, and how to continue a stopped review.

### `revisit`

Walks an XML training-data file and presents its skipped sequences for tagging. A
skipped sequence is a `<crf:SkippedSequence>` element, which holds the text of a
sequence and no tags, as in
`<crf:SkippedSequence>123 Main St N/A</crf:SkippedSequence>`. The output holds
every sequence of the input in its original position: tagged sequences pass
through as read, and a `crf:Provenance` header is carried over. Comments in the
input are not kept.

On each sequence, `A` writes it with the text and tags on screen and `S` writes
it back as skipped, with the text from the input. A sequence that cannot be
prepared, such as one in which the tokenizer finds no tokens, is reported with a
warning and stays skipped.

Running the same command again continues a run that you stopped with `X` or that
was killed. The command continues by counting the entries in the output, so keep
each output with the input it came from, and do not add or remove sequences in
that input between runs. The output is incomplete until the closing message says
otherwise.

```bash
crf revisit --input labeled.xml --output revisited.xml
crf revisit --input labeled.xml --output revisited.xml --model pos.crf
```

| Flag                      | Required | Default  | Notes                                                                                   |
| ------------------------- | -------- | -------- | --------------------------------------------------------------------------------------- |
| `--input`, `-i`           | yes      | —        | XML training-data file with skipped sequences to tag.                                   |
| `--output`, `-o`          | yes      | —        | XML output, a different file from the input. An existing output is continued.           |
| `--model`, `-m`           | no       | none     | Path to a serialized model. Without it, the sequences are tagged without suggestions.   |
| `--feature-configuration` | no       | none     | Feature-configuration file that declares the extractors, overriding any registered one. |
| `--tagger-loader`         | no       | `mallet` | Model loader to select when more than one is on the classpath.                          |
| `--threshold`, `-t`       | no       | `0.80`   | Confidence below which tokens are highlighted. Must be in `[0.0, 1.0]`.                 |
| `--help`, `-h`            | —        | —        | Print the usage banner and exit.                                                        |
| `--version`, `-V`         | —        | —        | Print the version and exit.                                                             |

The interactive prompt is the same one `annotate` uses; run `crf revisit --help`
for the authoritative flag list.

## Exit codes

All four subcommands share one contract. The root `crf` command with no
subcommand prints usage and exits `2`.

| Code | Meaning                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| ---- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `0`  | The run completed, including a run you stopped and a run with nothing left to do (or `--help` / `--version` was requested).                                                                                                                                                                                                                                                                                                                                          |
| `1`  | Startup or run failure: services could not be resolved, the terminal could not be opened, a supplied model could not be read, a precondition failed (such as no interactive terminal, an output that cannot be continued, or a `review` model that splits a stored sequence into other tokens), or the run itself threw. A stack trace with this code means the failure was not one `crf` recognizes: an I/O error, or a defect in `crf` or in a registered service. |
| `2`  | Picocli rejected the arguments: an unknown or missing subcommand, a missing required flag, an invalid threshold, or an unknown option.                                                                                                                                                                                                                                                                                                                               |
