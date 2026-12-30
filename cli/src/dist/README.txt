# crf

The `crf` command-line tool: an interactive front end for building and
maintaining CRF training data. This archive is a self-contained distribution,
and the start scripts under `bin/` launch it.

## Requirements

Java 21 or later. The start scripts locate it through `JAVA_HOME`, falling back
to `java` on the `PATH`.

## Running

Run `bin/crf` on Linux and macOS, or `bin\crf.bat` on Windows:

```
bin/crf --help
bin/crf --version
```

With no subcommand, `crf` prints usage and exits `2`. Four subcommands do the
work.

`annotate` walks a plain-text input file line by line, tags each line through an
interactive prompt, and writes the accepted and skipped lines to an XML
training-data file. The same command continues a run that stopped partway:

```
bin/crf annotate --input addresses.txt --output training.xml
```

`retokenize` walks an existing XML training-data file, re-tokenizes each
sequence, re-tags the ones that no longer line up, and writes a corrected file.
The same command continues a run that stopped partway:

```
bin/crf retokenize --input training.xml --output retokenized.xml
```

`review` walks an existing XML training-data file, presents the sequences whose
stored tags a model considers unlikely, and writes a corrected file. The same
command continues a run that stopped partway:

```
bin/crf review --input training.xml --output reviewed.xml --model model.crf
```

`revisit` presents the skipped sequences of an XML training-data file, the
`crf:SkippedSequence` elements, and writes a file that holds them tagged. The
same command continues a run that stopped partway:

```
bin/crf revisit --input training.xml --output revisited.xml
```

The `--model <path>` flag names a trained model. It is optional for `annotate`,
`retokenize`, and `revisit`, which use it for tag suggestions, and required for
`review`. Run a subcommand with `--help`, such as `bin/crf review --help`, for
its full flag list.

## Registering your components

The tool ships with no domain logic of its own. Before it can tag anything you
register your implementations as `java.util.ServiceLoader` providers, at minimum
a `TagProvider`, plus the bundled `mallet` provider when you use `--model`. Drop
the provider JARs into `ext/` and `bin/crf` adds them to the classpath; see
`ext/README.txt`. With none registered, a run fails fast with guidance rather
than producing garbage.

## JVM options

Set `CRF_OPTS` to pass options to the JVM, for example
`CRF_OPTS=-Xmx2g bin/crf ...` to give a large model more heap.
```
