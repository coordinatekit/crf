# Contributing to CRF

Thank you for your interest in contributing to the CRF library! This document provides guidelines and instructions for
contributing.

## Code of Conduct

This project adheres to a [Code of Conduct](https://github.com/coordinatekit/.github/blob/main/CODE_OF_CONDUCT.md). By
participating, you are expected to uphold this code. Please report unacceptable behavior to conduct@coordinatekit.org.

## How to Contribute

### Reporting Bugs

Before creating a bug report, please check existing issues to avoid duplicates. Then open a
[bug report](https://github.com/coordinatekit/crf/issues/new?template=bug_report.yml), which walks through the
reproduction steps, environment, and expected/actual behavior a maintainer needs.

### Suggesting Enhancements

Enhancement suggestions are welcome! Open a
[feature request](https://github.com/coordinatekit/crf/issues/new?template=feature_request.yml) describing the
problem you're trying to solve and the solution you have in mind.

### Filing a Task

For internally driven work with no user-facing behavior change, such as a chore, refactor, doc update, or build/CI
change, open a [task](https://github.com/coordinatekit/crf/issues/new?template=task.yml) instead.

### Pull Requests

We use a fork and pull request workflow:

1. **Fork the repository** - Create your own fork of the project on GitHub

2. **Clone your fork**

   ```bash
   git clone https://github.com/YOUR_USERNAME/crf.git
   cd crf
   ```

3. **Create a feature branch**

   ```bash
   git checkout -b feature/your-feature-name
   ```

   Use descriptive branch names:
   - `feature/` for new features
   - `fix/` for bug fixes
   - `docs/` for documentation changes
   - `refactor/` for code refactoring

4. **Make your changes** - Write your code following our coding standards

5. **Write tests** - Add tests for any new functionality

6. **Run the test suite**

   ```bash
   ./gradlew test
   ```

7. **Check code formatting**

   ```bash
   ./gradlew spotlessCheck
   ```

   If formatting issues are found, fix them with:

   ```bash
   ./gradlew spotlessApply
   ```

8. **Commit your changes** using [Conventional Commits](https://www.conventionalcommits.org/) format:

   ```
   <type>[optional scope]: <description>
   ```

   **Allowed types**: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
   **Allowed scopes**: the Gradle modules included in `settings.gradle`

   The header and each body line are limited to 100 characters.

   Examples:

   ```bash
   git commit -m "feat(core): add token normalization"
   git commit -m "fix(mallet): handle empty training sequences"
   git commit -m "docs: update installation instructions"
   ```

   Run `pre-commit install` once to enable local commit message validation.

9. **Push to your fork**

   ```bash
   git push origin feature/your-feature-name
   ```

10. **Open a Pull Request** - Go to the original repository and create a pull request from your fork

## Development Setup

### Prerequisites

- Java 21 or higher
- Git

### Building the Project

```bash
# Build all modules
./gradlew build

# Build a specific module
./gradlew :core:build
./gradlew :mallet:build
./gradlew :annotator:build
./gradlew :cli:build
```

### Running Tests

```bash
# Run all tests
./gradlew test

# Run tests for a specific module
./gradlew :core:test
./gradlew :mallet:test
./gradlew :annotator:test
./gradlew :cli:test

# Run a specific test class
./gradlew :core:test --tests "org.coordinatekit.crf.core.InputSequenceTest"
```

### Code Coverage

```bash
./gradlew jacocoTestReport
```

Reports are generated in `<module>/build/reports/jacoco/`.

### Mutation Testing

[PITest](https://pitest.org) makes small changes to a module's compiled code, called mutants, and runs the module's
tests against each one. It covers every module except `verification`, which has no tests. It runs only when requested,
not as part of `check` or `build`, and by default it analyzes the whole module.

```bash
./gradlew pitest          # every module
./gradlew :core:pitest    # one module
```

Each module writes its own HTML report to `<module>/build/reports/pitest/index.html`, and there is no combined report.

Gradle skips a module's run when none of its inputs have changed. The task then reports `UP-TO-DATE` (or `FROM-CACHE`
with the build cache enabled) and prints no terminal summary. To run the analysis anyway, add `--rerun` to either command.

On a pull request, CI mutates a class only when its main source changed, or when the test named `{Class}Test.java` in
the same module and package changed. A change to a shared fixture, a helper, or any other test does not select the
classes it exercises. To see results for those, run PITest locally.

The `mutationTestChanged` task runs the same selection locally. Three properties narrow a run:

- `mutationTesting.changedSince` selects the classes changed since a Git revision.
- `mutationTesting.classesFile` reads the classes to mutate from a file.
- `mutationTesting.targetClasses` takes fully qualified class names, separated by commas.

```bash
./gradlew mutationTestChanged -PmutationTesting.changedSince=main
./gradlew :core:pitest -PmutationTesting.targetClasses=org.coordinatekit.crf.core.InputSequence
```

A run that selects a class writes the list to `build/mutation-testing/changed-classes.txt`. A run that selects none
leaves no list.

CI posts the results as a pull request comment, with an overall table and one row per source file. It runs
`mutationTestChanged` on the pull request, then again on the commit the pull request merges onto (`HEAD^1`), using the
class list from the first run. The comment compares the two: each ratio shows the base's value, the pull request's value,
and the change between them, and a file the base lacks shows as `new`. The base's reports are cached by the base SHA and
a hash of the class list, so a later push to the same pull request reuses them and runs only the change. When the base
run fails or times out, CI warns and caches nothing, so the comparison uses whatever reports the base produced and the next push tries again. A push
that selects no class has no list, so it skips the base run and updates an existing comment to say so, and posts no new
one. The push and Monday baseline runs no longer exist. To run every module in CI, dispatch the `Test` workflow, which
runs `./gradlew pitest` and reports without a comparison.

A pull request from a fork gets a read-only token, so CI cannot comment on it. Its results appear only in the job
summary on the workflow run page. The score is informational and fails no check. The [action's
README](https://github.com/coordinatekit/mutation-report#readme) defines each column.

A `SURVIVED` mutant means a test ran the line but no assertion caught the change. A `NO_COVERAGE` mutant means that no
test PITest ran reached the line. To judge how well the assertions catch changes, read "Test strength" in the terminal
summary, which is the share of mutants detected among those that tests ran.

## Coding Standards

### Code Style

This project uses the [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html), enforced via
Spotless. The Eclipse formatter profile comes from `org.coordinatekit.foundation:conventions` on Maven Central, so
the first build needs network access. Run `./gradlew spotlessApply` to automatically format your code.

### Null Safety

We use [JSpecify](https://jspecify.dev/) annotations for null safety:

- All parameters are assumed non-null by default
- Use `@Nullable` to explicitly mark nullable parameters or return values
- Avoid returning null when an empty collection or `Optional` is appropriate

### Exceptions

Before declaring, throwing, catching, or wrapping an exception, read the
[rules for contributors](docs/failure-architecture.md#rules-for-contributors) in the failure architecture guide.

### Testing

- Write unit tests for all new functionality
- Maintain or improve code coverage
- Use descriptive test method names that explain what is being tested
- Follow the Arrange-Act-Assert pattern

### Documentation

- Add Javadoc comments for all public classes and methods
- Keep documentation up to date with code changes
- Include usage examples in documentation where helpful

## Pull Request Guidelines

### Before Submitting

- [ ] Code compiles without errors (`./gradlew build`)
- [ ] All tests pass (`./gradlew test`)
- [ ] Code is properly formatted (`./gradlew spotlessCheck`)
- [ ] New code has appropriate test coverage
- [ ] Documentation is updated if needed

### PR Description

Your pull request description should include:

- A summary of the changes
- The motivation for the changes
- Any breaking changes
- Related issue numbers (e.g., "Fixes #123")

### Review Process

1. A maintainer will review your PR
2. Address any requested changes
3. Once approved, a maintainer will merge your PR

## Questions?

If you have questions about contributing, feel free to:

- Open an issue with the "question" label
- Reach out to the maintainers

Thank you for contributing!
