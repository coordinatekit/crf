# Annotator

A terminal-based interactive annotator that walks a user through tagging
sequences for CRF training. It reads an input through a `TrainingDataReader`,
presents each sequence in a JLine-rendered table, accepts edits to its tags and
text, and appends each accepted or skipped sequence to a training data file,
flushing it as it goes. The `crf annotate` command reads one sequence per line
of plain text and writes XML. In XML, the closing tag is written when the file
is closed on exit, so the document is completed on a clean exit, not on each
acceptance.

## When to use this

- You have raw text (one sequence per line) and need to build the training data
  the rest of the library consumes.
- You have a preliminary model and want to tag-and-correct rather than tag
  from scratch.
- You want resumable work across multiple sessions: re-running against the
  same output file continues after the last entry written.

If you only need to _programmatically_ generate training data, depend on
`core` directly and call `XmlTrainingData.writer(...)` or
`XmlTrainingData.appendingWriter(...)`. The annotator is the human-in-the-loop
layer on top.

## Running it

The annotator runs through the `crf annotate` command in the `cli` module. There
is no `main` to write: `crf` discovers your components through `ServiceLoader` and
assembles the annotator for you. See [`cli/README.md`](../cli/README.md) for how
to depend on the module, register your components as services, and the full flag
and exit-code reference.

The annotator module itself (`AnnotationSession`, `AnnotationSessionRunner`,
`AnnotationSessionConfiguration`) stays a plain library, so you can still embed
the flow directly if the `crf` command doesn't fit.

## Supplying a format from Java

A session configuration takes a format beside each file and has no default one,
so an embedding application supplies both, and a session can read one format and
write another. To tag raw text, the input format is a reader that returns each
line as an untagged entry. The library has no public reader for raw text, so the
application supplies one, such as `rawText` below, which reads UTF-8 and leaves
out blank lines. The output is XML:

```java
TrainingDataReader<String> rawText = input -> new BufferedReader(
        new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder())
).lines().filter(line -> !line.isBlank()).map(TrainingEntry::untagged);
AnnotationSessionConfiguration<String> configuration = AnnotationSessionConfiguration.<String>builder()
        .commandName("annotate")
        .input(inputFile, rawText)
        .output(outputFile, new XmlTrainingData<>(tagProvider))
        .build();
int exitCode = AnnotationSessionRunner.run(
        configuration,
        terminal -> AnnotationSession.<String>builder()
                .tagProvider(tagProvider)
                .tokenizer(tokenizer)
                .filter(EntryFilters.all())
                .taggingInterface(
                        TerminalTaggingInterface.<String>builder()
                                .tagProvider(tagProvider)
                                .terminal(terminal)
                                .build()
                )
                .build()
);
```

The `crf retokenize` command runs the same kind of session with the
`EntryFilters.misaligned` rule, which selects the stored sequences that the
tokenizer now splits differently.

A session carries provenance over to a new output when the input format can read
it, as `XmlTrainingData` can. The output format must then be able to write it, or
the configuration's `build()` fails. To drop provenance instead, pass a method
reference such as `xml::readEntries` as the reader.

A format that uses a tag provider must be given the same one as the builder. To
have a file it cannot use reported as one line, a format throws an exception that
implements `CrfInputException`.

## Reviewing labels

A session with the `EntryFilters.doubtful` rule looks for stored tags that a
model disagrees with and writes a corrected copy of the training data. The
`crf review` command in the `cli` module runs this flow. From Java, give the rule
and the session the same tagger:

```java
XmlTrainingData<String> xml = new XmlTrainingData<>(tagProvider);
AnnotationSessionConfiguration<String> configuration = AnnotationSessionConfiguration.<String>builder()
        .commandName("review")
        .input(inputFile, xml)
        .output(outputFile, xml)
        .build();
int exitCode = AnnotationSessionRunner.run(
        configuration,
        terminal -> {
            CrfTagger<String> tagger = loader.load(
                    modelFile,
                    featureExtractor,
                    featureFormat,
                    tagProvider,
                    tokenizer
            );
            return AnnotationSession.<String>builder()
                    .tagProvider(tagProvider)
                    .tokenizer(tokenizer)
                    .tagger(tagger)
                    .filter(EntryFilters.doubtful(tagger, 0.80))
                    .taggingInterface(
                            TerminalTaggingInterface.<String>builder()
                                    .tagProvider(tagProvider)
                                    .terminal(terminal)
                                    .threshold(0.80)
                                    .build()
                    )
                    .build();
        }
);
```

The `loader` is a `CrfTaggerLoader`, such as `MalletCrfTaggerLoader`, and
`featureExtractor` and `featureFormat` match those the model was trained with.
Load the tagger inside the factory, which the runner calls only after the files
pass their checks and only when there is work to do. A tagger loaded before
`run` delays the report of a wrong path, and is loaded even when the output is
already complete.

A sequence is presented when the model gives any of its stored tags a probability
strictly below the threshold, so at `0.80` a tag scoring `0.79` flags its
sequence and one scoring `0.80` does not. A tag that the model does not hold
scores `0.0`. Untagged entries are passed over.

The tagger must split the text of every stored sequence into the stored tokens.
Every sequence is checked before anything is written, and the first that splits
differently ends the run with a `TokenMismatchException`. Retokenizing repairs a
different split, but not spacing that was never stored. A sequence that the
tagger rejects with an exception is reported with a warning and written as
skipped.

## Per-sequence actions

The sequence screen accepts a single key plus `<enter>`:

- `A` — accept the current tagging and write the sequence.
- `<number>` — edit the tag for that token (1-based).
- `E` — edit the text of the sequence.
- `S` — skip; the text from the input is written as a skipped entry without tags,
  and the next run does not present it again.
- `U` — undo the last change to a tag or to the text.
- `X` — exit; previously accepted sequences are preserved.

When the text arrived with stored tags, as in a `retokenize` or `review` run,
skipping drops them from the output. They remain only in the input.

The tag screen, which `<number>` opens, names the token's current tag and
accepts:

- `<number>` plus `<enter>` — select the tag listed under that number.
- Text plus `<enter>` — find a tag by name, ignoring case. A full name, or text
  that matches one tag, selects it. Text that matches several lists only those.
- `<enter>` — list every tag again.
- Ctrl-C — cancel and return to the sequence screen.

The editor, which `E` opens, starts with the text of the sequence at the prompt
and accepts:

- `<enter>` — apply the text. It is tokenized and tagged again, and a token
  outside the edited part keeps its tag. Unchanged text changes nothing.
- Ctrl-C — cancel and return to the sequence screen.

A text that cannot be prepared reopens the editor with the reason and the text as
typed.

## Resume behavior

An annotation session, which the `annotate`, `retokenize`, `review`, and
`revisit` commands run, continues by position. The output holds one entry for
each settled entry of the input, accepted or skipped, in the same order, so a
later run counts those entries, prints `Continuing at sequence N of M.`, and
starts after them. Nothing is compared by content, so keep each output with the
input it came from, and leave that input's sequences as they are between runs.
Changing the tokenizer does not move the position, but entries already written
keep their tokens.
