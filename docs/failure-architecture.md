---
title: Failure Architecture
---

A failure in this library is one of four kinds, and the exception's type says which. Input and configuration failures are expected: the person running the program can fix them, so a message is enough. I/O failures and defects are not, and their stack traces matter.

## Kinds of failure

| Kind          | What is at fault                       | How to recognize it                     | Example                                          |
| ------------- | -------------------------------------- | --------------------------------------- | ------------------------------------------------ |
| Input         | What one run was given                 | Implements `CrfInputException`          | A training data file is not well-formed XML      |
| Configuration | The setup                              | Implements `CrfConfigurationException`  | Two tokenizers are registered and none is chosen |
| I/O           | A read or write                        | `IOException` or `UncheckedIOException` | The disk fills while a model is being saved      |
| Defect        | A bug in this library or in its caller | Any other exception                     | A schema bundled with the library is missing     |

The same setup succeeds with different input after an input failure. After a configuration failure, every run fails the same way until the setup changes.

`CrfInputException` and `CrfConfigurationException` are marker interfaces that extend `CrfException`. An exception that implements either one is an expected failure. When the library throws an exception that implements neither, it is an I/O failure or a defect. Test for the marker rather than the JDK superclass, which can mislead: `EmptyTagSetException` extends `IllegalStateException` and is a configuration failure.

One setup mistake falls outside these kinds. A provider that is registered incorrectly, such as a class that does not implement the interface it is registered under, makes `ServiceLoader` throw `ServiceConfigurationError`. It is an `Error` with no marker, so `catch (RuntimeException)` never sees it, although the setup is at fault.

### Files that cannot be read

A missing file can be a marked failure or an I/O failure, depending on when it is discovered. A check that runs before the work and finds a named file unusable throws a marked exception. A read or write that fails during the work throws `IOException` or `UncheckedIOException`.

For example, a feature configuration can name a dictionary file. The library checks that a local dictionary opens while it validates the configuration, so a wrong path throws `FeatureConfigurationException`, which gives the location of the setting to fix. A dictionary at an `https:` URL is not checked first, so an unreachable one throws `UncheckedIOException` when it is opened.

### Files with the wrong encoding

A file that is not in its declared encoding, or that declares an unsupported one, is at fault itself. The JDK reports both problems as subclasses of `IOException`, and the library translates them to the input or configuration exception for that file. Training data that is not valid UTF-8 throws `InvalidTrainingDataException`, and a dictionary with the same problem throws `InvalidDictionaryException` when it is passed to `XPathFeatureExtractor`, or `FeatureConfigurationException` when a feature configuration names it.

## Handling failures

Java cannot catch an interface, so code that reports expected failures catches `RuntimeException`, tests for `CrfException`, and rethrows everything else:

```java
try {
    trainer.train(Path.of("training.xml"), Path.of("model.crf"));
} catch (RuntimeException exception) {
    if (!(exception instanceof CrfException)) {
        throw exception;
    }
    System.err.println("Training failed: " + exception.getMessage());
}
```

The rethrow keeps the stack trace of a defect or an `UncheckedIOException`. The checked `IOException` that `train` declares is not a `RuntimeException`, so it reaches the caller too.

The `crf` command reports failures this way. It prints an expected failure as one line, and a stack trace means an I/O failure or a defect. Both exit with code `1`.

### Continuing after an input failure

A program that processes many inputs can skip a bad one and continue. Test for `CrfInputException` in that case, because a configuration failure would repeat for every input:

```java
for (Path file : trainingFiles) {
    try {
        trainingData.validate(file);
    } catch (RuntimeException exception) {
        if (!(exception instanceof CrfInputException)) {
            throw exception;
        }
        System.err.println("Skipping " + file + ": " + exception.getMessage());
    }
}
```

A file that is missing or cannot be read stops this loop, because `validate` throws `UncheckedIOException` for it.

When only one failure is of interest, catch its class directly. For example, `CrfTagger.tag` throws `InvalidInputException` for blank text, so a program that tags lines from a file can catch that class to skip blank lines.

### Failures from a stream

Training data is read lazily. The `XmlTrainingData.readEntries` and `readSequences` methods each return a stream, and a malformed sequence partway through the file throws `InvalidTrainingDataException` when the stream reaches it. So does a token under a tag that the `TagProvider` does not list, unless its tag set is empty. A failed read throws `UncheckedIOException` at the same point. The `try` block must therefore cover the code that consumes the stream as well as the call that returns it.

### Runners and application components

The `AnnotationSessionRunner.run`, `AnnotatorRunner.run`, and `ReviewRunner.run` methods print an expected failure to standard error and return `1`. Any other exception propagates.

Components supplied by the application, such as a `Tokenizer` or a `FeatureExtractor`, can throw exceptions of their own. The library does not translate them, except for an `IllegalArgumentException` from a `FeatureExtractorFactory`, which becomes a `FeatureConfigurationException` that names the feature extractor's type. A component can implement `CrfInputException` or `CrfConfigurationException` on its own unchecked exceptions, and code that tests for the markers, including the runners, then reports them as expected failures.

An input failure from a `Tokenizer` or a `CrfTagger` does not end an `annotate` run or an annotation session, such as a `retokenize` run. The `annotate` command warns and skips the line, and a session skips the sequence with a warning. A session does the same for an unexpected exception from either component, and logs its stack trace. The same failure from a `CrfTagger` fails a `TrainingDataReviewer` review before anything is written, because a sequence the tagger rejects has no scores. The review throws `RejectedSequenceException`, which quotes the tagger's reason. An input failure from writing the output, such as a sequence that holds a character XML does not allow, does end an `annotate` run or a session. A configuration failure ends the run.

The Javadoc for each method lists the exceptions it throws.

## Rules for contributors

### Choosing an exception

| Failure                                        | Throw                                                          |
| ---------------------------------------------- | -------------------------------------------------------------- |
| What this run was given is at fault            | A custom exception that implements `CrfInputException`         |
| The setup is at fault                          | A custom exception that implements `CrfConfigurationException` |
| A read or write failed                         | `IOException` or `UncheckedIOException`                        |
| The caller passed `null`                       | `NullPointerException`                                         |
| The caller passed an invalid value             | `IllegalArgumentException`                                     |
| The caller left a required builder value unset | `IllegalStateException`                                        |
| The library is broken                          | `IllegalStateException`                                        |

A bad value is an input failure when it comes from the data being processed, and misuse when it comes from the calling code. Blank text passed to `CrfTagger.tag` is an input failure, because the text usually comes from a file or a user. A negative window size is misuse, because a programmer wrote it.

Reuse an existing custom exception when one fits.

### Declaring an exception

A custom exception extends a JDK exception directly, is `final`, declares its own `serialVersionUID`, and implements exactly one of the two markers. It never implements `CrfException` directly. Each module's `ArchitectureTest` enforces these rules.

Two more rules are left to review. The exception is unchecked, because the pattern for reporting expected failures catches `RuntimeException`. Its `serialVersionUID` is annotated with `@Serial`, which the test cannot check because the annotation is not kept in the class file.

```java
public final class DuplicateFactoryTypeException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;
    // constructors
}
```

### Translating an exception

When you wrap an exception, choose the marker that fits the operation you are in, even if the original had a different one. Keep the original as the cause.

For example, `Serializables` reports a corrupt model as an input failure, because the file is what that call was given. The `crf` command wraps it in a configuration failure, because the model is part of the command's setup.

Catch the JDK's encoding exceptions before `IOException`, and translate them to the input or configuration exception for the file. XML parsers throw `CharConversionException` and `UnsupportedEncodingException`, and methods that read text, such as `Files.readString`, throw `CharacterCodingException`.

### Reporting an exception

Use the pattern in [Handling failures](#handling-failures) to report expected failures. Never turn a defect or an I/O failure into a one-line message, because that hides the stack trace needed to fix it.
