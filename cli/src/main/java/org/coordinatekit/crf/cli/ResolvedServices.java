/*
 * Copyright 2025-present Andy Marek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.coordinatekit.crf.cli;

import org.coordinatekit.crf.core.CrfException;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.spi.AmbiguousServiceException;
import org.coordinatekit.crf.core.spi.CrfServices;
import org.coordinatekit.crf.core.spi.UnknownServiceException;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.CrfTaggerLoader;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

/**
 * The resolved set of services a command needs: a tag provider, a tokenizer, a feature format, an
 * optional full and key feature extractor, and an optional model loader.
 *
 * <p>
 * Each slot is resolved independently by {@link Builder#resolve()} with the precedence
 * {@code explicit > single service-provider implementation > built-in default}. The full feature
 * extractor has no built-in default: when none is supplied or discovered it resolves to
 * {@code null}, and callers can warn before tagging without features. The key feature extractor has
 * no built-in default either: when neither is supplied nor discovered it resolves to {@code null}.
 * The feature format always resolves to a non-null value (the single registered format, or the
 * built-in fallback). The set is internally untyped — the tag type is erased to a wildcard —
 * because the slots come from independent sources that cannot prove their agreement at compile
 * time. The companion {@link ResolvedServicesFactory} assembles them into a typed annotator or
 * training data reviewer with the unchecked casts that gap requires, and into a session by
 * capturing the tag type. The resolved {@link FeatureExtractor}, {@link FeatureFormat}, and
 * {@link TagProvider} are threaded into both the tagger (via {@link #loadTagger}) and the runner's
 * verbose view, so they are coherent by construction; the key extractor feeds the runner's key view
 * only. {@link CrfTaggerLoader#load} is generic in the tag type, so the tagger it returns is bound
 * to the services it is handed rather than to a type of its own (see {@link CrfTaggerLoader}).
 *
 * @see Builder
 * @see ResolvedServicesFactory
 */
@NullMarked
final class ResolvedServices {
    /**
     * Assembles a resolved set of services, applying the discovery chain and built-in defaults at
     * {@link #resolve()}.
     *
     * <p>
     * Explicit setters override discovery and are intended for tests and embedding callers; the
     * {@link CrfLauncher} leaves them unset so every slot is resolved from the classpath.
     */
    static final class Builder {
        private @Nullable FeatureExtractor fullFeatureExtractor;
        private @Nullable FeatureExtractor keyFeatureExtractor;
        private @Nullable CrfTaggerLoader taggerLoader;
        private @Nullable String taggerLoaderName;
        private @Nullable TagProvider<?> tagProvider;
        private @Nullable Tokenizer tokenizer;

        private Builder() {}

        /**
         * Sets an explicit full feature extractor, overriding service discovery.
         *
         * @param fullFeatureExtractor the full feature extractor
         * @return this builder
         */
        Builder fullFeatureExtractor(FeatureExtractor fullFeatureExtractor) {
            this.fullFeatureExtractor = fullFeatureExtractor;
            return this;
        }

        /**
         * Sets an explicit key feature extractor, overriding service discovery.
         *
         * @param keyFeatureExtractor the key feature extractor
         * @return this builder
         */
        Builder keyFeatureExtractor(FeatureExtractor keyFeatureExtractor) {
            this.keyFeatureExtractor = keyFeatureExtractor;
            return this;
        }

        /**
         * Resolves every slot and returns an immutable resolved set of services.
         *
         * <p>
         * The tokenizer defaults to {@link WhitespaceTokenizer}; the feature format defaults to the single
         * registered format or the built-in fallback; the full feature extractor defaults to absent (the
         * tagger then runs without features); the key feature extractor defaults to absent as well; the
         * tagger loader defaults to absent; the tag provider has no built-in default (tag-set inference is
         * not yet implemented) and must be supplied explicitly or by a single registered service.
         *
         * @return the resolved set of services
         * @throws CrfStartupException if no tag provider can be resolved, or any slot has more than one
         *         registered implementation
         */
        ResolvedServices resolve() {
            Tokenizer resolvedTokenizer;
            FeatureFormat resolvedFeatureFormat;
            FeatureExtractor resolvedFullFeatureExtractor;
            FeatureExtractor resolvedKeyFeatureExtractor;
            CrfTaggerLoader resolvedTaggerLoader;
            TagProvider<?> resolvedTagProvider;
            try {
                resolvedTokenizer = CrfServices.tokenizer(tokenizer);
                resolvedFeatureFormat = CrfServices.featureFormat();
                resolvedFullFeatureExtractor = CrfServices.fullFeatureExtractor(fullFeatureExtractor).orElse(null);
                resolvedKeyFeatureExtractor = CrfServices.keyFeatureExtractor(keyFeatureExtractor).orElse(null);
                resolvedTaggerLoader = CrfServices.taggerLoader(taggerLoader, taggerLoaderName).orElse(null);
                resolvedTagProvider = CrfServices.tagProvider(tagProvider)
                        .orElseThrow(
                                () -> new CrfStartupException(
                                        "no TagProvider is available: register a TagProvider service"
                                                + " (a META-INF/services/org.coordinatekit.crf.core.TagProvider entry)"
                                                + " so the launcher can build the label space"
                                )
                        );
            } catch (UnknownServiceException exception) {
                throw unknownServiceStartupException(exception);
            } catch (AmbiguousServiceException exception) {
                throw ambiguityStartupException(exception);
            }
            return new ResolvedServices(
                    resolvedTagProvider,
                    resolvedTokenizer,
                    resolvedFeatureFormat,
                    resolvedFullFeatureExtractor,
                    resolvedKeyFeatureExtractor,
                    resolvedTaggerLoader
            );
        }

        /**
         * Sets an explicit model loader, overriding service discovery.
         *
         * @param taggerLoader the tagger loader
         * @return this builder
         */
        Builder taggerLoader(CrfTaggerLoader taggerLoader) {
            this.taggerLoader = taggerLoader;
            return this;
        }

        /**
         * Sets the name of the tagger loader to select, used when more than one loader is registered.
         *
         * <p>
         * A {@code null} name (the default) resolves the loader by discovery alone; a non-null name picks
         * the registered loader whose {@link CrfTaggerLoader#name()} matches, and fails fast if none does.
         * Ignored when an explicit {@link #taggerLoader(CrfTaggerLoader)} is set.
         *
         * @param taggerLoaderName the loader name to select, or {@code null} to resolve by discovery
         * @return this builder
         */
        Builder taggerLoaderName(@Nullable String taggerLoaderName) {
            this.taggerLoaderName = taggerLoaderName;
            return this;
        }

        /**
         * Sets an explicit tag provider, overriding service discovery.
         *
         * @param tagProvider the tag provider
         * @return this builder
         */
        Builder tagProvider(TagProvider<?> tagProvider) {
            this.tagProvider = tagProvider;
            return this;
        }

        /**
         * Sets an explicit tokenizer, overriding service discovery and the built-in default.
         *
         * @param tokenizer the tokenizer
         * @return this builder
         */
        Builder tokenizer(Tokenizer tokenizer) {
            this.tokenizer = tokenizer;
            return this;
        }
    }

    private final FeatureFormat featureFormat;
    private final @Nullable FeatureExtractor fullFeatureExtractor;
    private final @Nullable FeatureExtractor keyFeatureExtractor;
    private final @Nullable CrfTaggerLoader taggerLoader;
    private final TagProvider<?> tagProvider;
    private final Tokenizer tokenizer;

    private ResolvedServices(
            TagProvider<?> tagProvider,
            Tokenizer tokenizer,
            FeatureFormat featureFormat,
            @Nullable FeatureExtractor fullFeatureExtractor,
            @Nullable FeatureExtractor keyFeatureExtractor,
            @Nullable CrfTaggerLoader taggerLoader
    ) {
        this.featureFormat = featureFormat;
        this.fullFeatureExtractor = fullFeatureExtractor;
        this.keyFeatureExtractor = keyFeatureExtractor;
        this.tagProvider = tagProvider;
        this.taggerLoader = taggerLoader;
        this.tokenizer = tokenizer;
    }

    /**
     * Re-words an {@link AmbiguousServiceException} into a {@link CrfStartupException} with
     * launcher-facing guidance, preserving the original as the cause.
     *
     * @param exception the ambiguity raised while resolving a slot
     * @return a startup exception naming the conflicting implementations and how to resolve them
     */
    static CrfStartupException ambiguityStartupException(AmbiguousServiceException exception) {
        String resolution = "; leave exactly one on the classpath or provide one explicitly";
        if (exception.serviceType() == CrfTaggerLoader.class) {
            resolution += ", or pass --tagger-loader <name>";
        }
        return new CrfStartupException(
                "multiple " + exception.serviceName() + " service implementations found on the classpath: "
                        + String.join(", ", exception.implementationNames()) + resolution,
                exception
        );
    }

    /**
     * Returns a new builder for assembling and resolving a resolved set of services.
     *
     * @return a new builder with no explicit overrides
     */
    static Builder builder() {
        return new Builder();
    }

    private static FeatureExtractor emptyFeatureExtractor() {
        return (sequence, position) -> Set.of();
    }

    /**
     * Returns the resolved feature format, never {@code null}.
     *
     * <p>
     * The format renders each structured feature to the flat string the model's alphabet stores and the
     * terminal display shows. It is threaded into the tagger (via {@link #loadTagger}) and the runner's
     * terminal interface so both render features the same way the model was trained against.
     *
     * @return the feature format
     */
    FeatureFormat featureFormat() {
        return featureFormat;
    }

    /**
     * Returns the resolved full feature extractor, or {@code null} when none was supplied or
     * discovered.
     *
     * <p>
     * The full extractor is the model's extractor: it feeds the tagger (via {@link #loadTagger}) and
     * the runner's verbose view. There is no built-in default; a {@code null} extractor means the
     * tagger runs without features and callers should warn the user.
     *
     * @return the full feature extractor, or {@code null}
     */
    @Nullable
    FeatureExtractor fullFeatureExtractor() {
        return fullFeatureExtractor;
    }

    /**
     * Returns the resolved key feature extractor, or {@code null} when none was supplied or discovered.
     *
     * <p>
     * The key extractor feeds the runner's key view; a {@code null} extractor means the runner offers
     * only the verbose view.
     *
     * @return the key feature extractor, or {@code null}
     */
    @Nullable
    FeatureExtractor keyFeatureExtractor() {
        return keyFeatureExtractor;
    }

    /**
     * Loads the tagger for {@code modelPath}, or returns {@code null} when no model was supplied.
     *
     * <p>
     * The tagger is built over the full feature extractor — the model's extractor — so its feature type
     * matches the verbose view's.
     *
     * @param modelPath the serialized model to load, or {@code null} to run without tag suggestions
     * @return the loaded tagger, or {@code null} if {@code modelPath} is {@code null}
     * @throws CrfStartupException if a model was supplied but no {@link CrfTaggerLoader} is available,
     *         or loading fails with a {@link CrfException}
     * @throws IOException if reading the model fails
     */
    @Nullable
    CrfTagger<?> loadTagger(@Nullable Path modelPath) throws IOException {
        return loadTagger(tagProvider, modelPath);
    }

    /**
     * Loads the tagger for {@code modelPath} with its tag type captured, or returns {@code null} when
     * no model was supplied. It is otherwise {@link #loadTagger(Path)}.
     *
     * @param tagProvider this object's own {@link #tagProvider()}, passed to capture its type
     * @param modelPath the serialized model to load, or {@code null} to run without tag suggestions
     * @param <T> the tag type
     * @return the loaded tagger, or {@code null} if {@code modelPath} is {@code null}
     * @throws CrfStartupException if a model was supplied but no {@link CrfTaggerLoader} is available,
     *         or loading fails with a {@link CrfException}
     * @throws IOException if reading the model fails
     */
    @Nullable
    <T extends Comparable<T>> CrfTagger<T> loadTagger(TagProvider<T> tagProvider, @Nullable Path modelPath)
            throws IOException {
        if (modelPath == null) {
            return null;
        }
        CrfTaggerLoader requiredTaggerLoader = requireTaggerLoader(modelPath);
        FeatureExtractor resolvedFeatureExtractor = fullFeatureExtractor != null ? fullFeatureExtractor
                : emptyFeatureExtractor();
        try {
            return requiredTaggerLoader
                    .load(modelPath, resolvedFeatureExtractor, featureFormat, tagProvider, tokenizer);
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfException)) {
                throw exception;
            }
            throw CrfStartupException.loadFailure("the model from " + modelPath, exception);
        }
    }

    /**
     * Returns the resolved model loader for a command that was given a model, failing if there is none.
     *
     * @param modelPath the model named on the command line, reported in the failure message
     * @return the tagger loader
     * @throws CrfStartupException if no {@link CrfTaggerLoader} is available
     */
    CrfTaggerLoader requireTaggerLoader(Path modelPath) {
        if (taggerLoader == null) {
            throw new CrfStartupException(
                    "a model was supplied (--model " + modelPath
                            + ") but no TaggerLoader service is available; the distribution bundles the"
                            + " mallet loader, so this means it was stripped from the classpath — restore"
                            + " the mallet module (or another TaggerLoader provider)"
            );
        }
        return taggerLoader;
    }

    /**
     * Returns the resolved model loader, or {@code null} if none was supplied or discovered.
     *
     * @return the tagger loader, or {@code null}
     */
    @Nullable
    CrfTaggerLoader taggerLoader() {
        return taggerLoader;
    }

    /**
     * Returns the resolved tag provider, which defines the label space.
     *
     * @return the tag provider
     */
    TagProvider<?> tagProvider() {
        return tagProvider;
    }

    /**
     * Returns the resolved tokenizer.
     *
     * @return the tokenizer
     */
    Tokenizer tokenizer() {
        return tokenizer;
    }

    /**
     * Re-words an {@link UnknownServiceException} into a {@link CrfStartupException} with
     * launcher-facing guidance, preserving the original as the cause.
     *
     * <p>
     * Raised when {@code --tagger-loader} names a loader no registered provider carries; the message
     * lists the names a user could pick instead.
     *
     * @param exception the unknown-name failure raised while resolving the tagger loader
     * @return a startup exception naming the unknown loader and the available names
     */
    static CrfStartupException unknownServiceStartupException(UnknownServiceException exception) {
        return new CrfStartupException(
                "no " + exception.serviceName() + " named \"" + exception.requestedName()
                        + "\" is on the classpath; available: "
                        + (exception.availableNames().isEmpty() ? "(none)"
                                : String.join(", ", exception.availableNames())),
                exception
        );
    }
}
