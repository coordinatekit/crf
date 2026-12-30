# Annotator

A terminal-based interactive annotator that walks a user through tagging
sequences for CRF training. It reads an input through a `TrainingDataReader`,
presents each sequence in a JLine-rendered table, accepts per-token edits, and
appends each accepted or skipped sequence to a training data file, flushing it as
it goes. The `crf annotate` command reads one sequence per line of plain text and
writes XML. In XML, the closing tag is written when the file is closed on exit,
so the document is completed on a clean exit, not on each acceptance.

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

`TrainingDataReviewer.builder()` and `AnnotationSessionConfiguration.builder()`
have no default format, so an embedding application supplies one. The reviewer
takes one object that handles both reading and writing, as `XmlTrainingData`
does, through `trainingData`, as shown under
[Reviewing labels](#reviewing-labels).

A session configuration takes a format beside each file instead, so an
annotation session can read one format and write another. To tag raw text, the
input format is a reader that returns each line as an untagged entry. The library
has no public reader for raw text, so the application supplies one, such as
`rawText` below, which reads UTF-8 and leaves out blank lines. The output is XML:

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

A `TrainingDataReviewer` looks for stored tags that a model disagrees with and
writes a corrected copy of the training data. The `crf review` command in the
`cli` module runs this flow. From Java, build the reviewer yourself:

```java
TrainingDataReviewer<String> reviewer = TrainingDataReviewer.<String>builder()
        .tagProvider(tagProvider)
        .tagger(tagger)
        .taggingInterface(taggingInterface)
        .terminal(terminal)
        .trainingData(new XmlTrainingData<>(tagProvider))
        .build();
reviewer.review(inputFile, outputFile, 1);
```

A sequence is presented when the model gives any of its stored tags a probability
strictly below the threshold. The default is `0.80`, so a tag scoring `0.79`
flags its sequence and one scoring `0.80` does not. Set another value with
`threshold`.

The last argument of `review` is the 1-based number of the first sequence to
review. Skipped sequences count toward that number. Earlier sequences are written
as stored. After an exit, the closing message gives the number to start at when
reviewing the output file.

The tagger must accept the text of every stored sequence and split it into the
stored tokens. Every sequence is checked, including those before the start, and
nothing is presented or written if one fails. The review throws
`RejectedSequenceException` if the tagger rejects any sequence, and otherwise
`TokenMismatchException` if it splits any differently. Retokenizing repairs a
different split, but neither a rejected sequence nor spacing that was never
stored.

A completed review writes one sequence for each input sequence, in order. A
review that throws partway can leave a well-formed output holding only the
sequences written so far, which looks complete.

## Per-sequence actions

The sequence screen accepts a single key plus `<enter>`:

- `A` — accept the current tagging and write the sequence.
- `<number>` — edit the tag for that token (1-based).
- `S` — skip; the text is written as a skipped entry without tags, and the next
  run does not present it again.
- `U` — undo the last per-token edit.
- `X` — exit; previously accepted sequences are preserved.

In a label review, `S` writes the sequence as stored, and `X` writes it and every
later sequence as stored.

When the text arrived with stored tags, as in a `retokenize` run, skipping drops
them from the output. They remain only in the input.

The edit screen accepts:

- `<number>` — select that tag.
- `C` — cancel and return to the sequence screen.

## Resume behavior

An annotation session, which the `annotate`, `retokenize`, and `revisit`
commands run, continues by position. The output holds one entry for each settled
entry of the input, accepted or skipped, in the same order, so a later run counts
those entries, prints `Continuing at sequence N of M.`, and starts after them.
Nothing is compared by content, so keep each output with the input it came from,
and leave that input's sequences as they are between runs. Changing the
tokenizer does not move the position, but entries already written keep their
tokens.
