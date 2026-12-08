package com.lqx.ragmcp.search;

import com.lqx.ragmcp.api.dto.AbstainDiagnostics;
import com.lqx.ragmcp.api.dto.SearchRequest;
import com.lqx.ragmcp.api.dto.SearchResponse;
import com.lqx.ragmcp.api.dto.SearchResultItem;
import com.lqx.ragmcp.api.error.ApiException;
import com.lqx.ragmcp.api.error.ErrorCode;
import com.lqx.ragmcp.config.AbstainProperties;
import com.lqx.ragmcp.config.RerankProperties;
import com.lqx.ragmcp.config.SearchProperties;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * POST /api/v1/search orchestration: validate -> concurrent vector/keyword candidates (with
 * independent timeout and automatic keyword fallback on vector/embedding failure in hybrid mode)
 * -> RRF -> rerank -> score-based abstention guard -> response.
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final int MAX_CONTENT_CHARS = 2000;

    private final QueryVectorProvider queryVectorProvider;
    private final SearchRepository searchRepository;
    private final SearchProperties properties;
    private final AbstainGuard abstainGuard;
    private final AnswerFallback answerFallback;
    private final MeterRegistry meterRegistry;
    private final ExecutorService routeExecutor;

    @Autowired
    public SearchService(QueryVectorProvider queryVectorProvider,
                         SearchRepository searchRepository,
                         SearchProperties properties,
                         AbstainGuard abstainGuard,
                         AnswerFallback answerFallback,
                         @Autowired(required = false) MeterRegistry meterRegistry) {
        this.queryVectorProvider = queryVectorProvider;
        this.searchRepository = searchRepository;
        this.properties = properties;
        this.abstainGuard = abstainGuard;
        this.answerFallback = answerFallback;
        this.meterRegistry = meterRegistry;
        AtomicInteger threadIndex = new AtomicInteger(1);
        this.routeExecutor = Executors.newFixedThreadPool(properties.getAsyncPoolSize(), runnable -> {
            Thread t = new Thread(runnable, "search-route-" + threadIndex.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    /** Convenience constructor for unit tests without a MeterRegistry. */
    public SearchService(QueryVectorProvider queryVectorProvider,
                         SearchRepository searchRepository,
                         SearchProperties properties,
                         AbstainGuard abstainGuard,
                         AnswerFallback answerFallback) {
        this(queryVectorProvider, searchRepository, properties, abstainGuard, answerFallback, null);
    }

    @PreDestroy
    public void shutdown() {
        routeExecutor.shutdownNow();
    }

    public SearchResponse search(SearchRequest request) {
        return search(request, LocalDate.now());
    }

    SearchResponse search(SearchRequest request, LocalDate today) {
        long startedAt = System.nanoTime();
        SearchQuery query = SearchRequestValidator.validate(request, today);

        RouteOutcome outcome = executeRoutes(query);
        List<SearchCandidate> vectorCandidates = outcome.vectorCandidates();
        List<SearchCandidate> keywordCandidates = outcome.keywordCandidates();
        boolean degraded = outcome.degraded();
        String degradedReason = outcome.degradedReason();

        String normalizedQuery = SectionTitleMatcher.normalizeQuestion(query.query());
        RerankProperties rerankConfig = properties.getRerank();
        boolean rerankEnabled = rerankConfig.isEnabled();
        // The rerank window is never smaller than topK: every returned result must be ordered by the
        // score the API documents. When rerank is off this collapses to the Phase 8 behaviour.
        int rerankWindow = Math.max(query.topK(), rerankConfig.getTopN());
        int fusionLimit = rerankEnabled ? rerankWindow : query.topK();
        // With rerank on, the title signal is applied inside the rerank score. Applying it to the
        // fusion ordering as well would count the same evidence twice and make "all weights zero"
        // differ from the plain RRF order.
        List<RrfFusion.ScoredCandidate> fused = RrfFusion.fuse(
                vectorCandidates, keywordCandidates, fusionLimit,
                rerankEnabled
                        ? candidate -> 0.0d
                        : candidate -> SectionTitleMatcher.boost(normalizedQuery, candidate.clausePath()),
                1.0d, properties.getKeywordWeight());

        final List<CandidateReranker.Result> ordered;
        if (rerankEnabled) {
            List<String> queryTerms = KeywordTerms.extract(
                    KeywordEscaper.keywordText(query.query(), properties.getKeywordMaxChars()),
                    properties.getKeywordMaxTerms());
            ordered = CandidateReranker.rerank(fused, cosineByChunkId(vectorCandidates),
                    queryTerms, normalizedQuery, rerankConfig, rerankWindow);
        } else {
            ordered = fused.stream()
                    .map(scored -> new CandidateReranker.Result(
                            scored.candidate(), scored.score(), scored.score()))
                    .toList();
        }

        List<SearchResultItem> mapped = ordered.stream()
                .limit(query.topK())
                .map(result -> toResponse(result, rerankEnabled ? result.rerankScore() : null))
                .toList();

        // When hybrid search degrades to keyword-only, there is no cosine evidence; do not abstain
        // solely for missing vector scores.
        boolean hasVectorEvidence = query.strategy().usesVector() && !degraded;
        AbstainDecision decision = abstainGuard.decide(vectorCandidates, hasVectorEvidence);

        final List<SearchResultItem> results;
        final String message;
        if (!decision.abstained() && !mapped.isEmpty()) {
            results = mapped;
            message = null;
        } else {
            // A keyword-only or degraded request has no cosine evidence. It must still never return
            // "results=[] and message=null"; an empty result is honestly reported as NO_MATCH.
            decision = decision.abstained() ? decision : decision.withReason(AbstainReason.NO_MATCH);
            results = List.of();
            message = answerFallback.fallback(null, decision.reason());
        }

        long tookMs = Math.max(0L, (System.nanoTime() - startedAt) / 1_000_000L);
        log.info("search completed strategy={} chunkStrategy={} mode={} topK={} rerank={} results={} "
                        + "abstained={} reason={} topScore={} candidateCount={} degraded={} degradedReason={} tookMs={}",
                query.strategy().apiValue(), query.chunkStrategy().dbValue(), query.versionMode(),
                query.topK(), rerankEnabled, results.size(), decision.abstained(), decision.reason(),
                decision.topScore(), decision.candidateCount(), degraded, degradedReason, tookMs);

        return new SearchResponse(query.query(), query.asOf(),
                query.chunkStrategy().dbValue(), query.strategy().apiValue(), tookMs,
                results, decision.abstained(),
                decision.abstained() ? decision.reason().name() : null,
                message, diagnostics(decision), degraded, degradedReason);
    }

    private RouteOutcome executeRoutes(SearchQuery query) {
        int limit = properties.getCandidateLimit();
        if (query.strategy() == SearchStrategy.VECTOR) {
            float[] queryVector = embedQuery(query.query());
            List<SearchCandidate> vector = searchRepository.vectorSearch(query, queryVector, limit);
            return new RouteOutcome(vector, List.of(), false, null);
        }
        if (query.strategy() == SearchStrategy.KEYWORD) {
            List<SearchCandidate> keyword = searchRepository.keywordSearch(query, limit, 1);
            return new RouteOutcome(List.of(), keyword, false, null);
        }

        // HYBRID: run vector and keyword routes concurrently with independent timeouts.
        int hybridMinTermHits = properties.getKeywordMinTermHits();
        CompletableFuture<List<SearchCandidate>> vectorFuture = CompletableFuture.supplyAsync(() -> {
            float[] queryVector = embedQuery(query.query());
            return searchRepository.vectorSearch(query, queryVector, limit);
        }, routeExecutor);

        CompletableFuture<List<SearchCandidate>> keywordFuture = CompletableFuture.supplyAsync(
                () -> searchRepository.keywordSearch(query, limit, hybridMinTermHits),
                routeExecutor);

        List<SearchCandidate> vectorCandidates = List.of();
        boolean degraded = false;
        String degradedReason = null;

        try {
            vectorCandidates = vectorFuture.get(properties.getVectorTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            vectorFuture.cancel(true);
            if (!properties.isVectorFallbackEnabled()) {
                keywordFuture.cancel(true);
                throw ApiException.embeddingTimeout("向量检索超时");
            }
            degraded = true;
            degradedReason = "VECTOR_TIMEOUT";
            recordDegradation(degradedReason, ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (!properties.isVectorFallbackEnabled()) {
                keywordFuture.cancel(true);
                rethrowUnchecked(cause);
            }
            degraded = true;
            degradedReason = classifyVectorFailure(cause);
            recordDegradation(degradedReason, cause);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            vectorFuture.cancel(true);
            degraded = true;
            degradedReason = "VECTOR_INTERRUPTED";
            recordDegradation(degradedReason, ex);
        }

        List<SearchCandidate> keywordCandidates = awaitKeyword(keywordFuture);

        // If hybrid degraded to keyword-only and the stricter hybrid minTermHits returned nothing,
        // relax to minTermHits=1 so pg_trgm fallback keeps recall comparable to explicit keyword mode.
        if (degraded && keywordCandidates.isEmpty() && hybridMinTermHits > 1) {
            keywordCandidates = searchRepository.keywordSearch(query, limit, 1);
        }

        return new RouteOutcome(vectorCandidates, keywordCandidates, degraded, degradedReason);
    }

    private List<SearchCandidate> awaitKeyword(CompletableFuture<List<SearchCandidate>> keywordFuture) {
        try {
            return keywordFuture.get(properties.getKeywordTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            keywordFuture.cancel(true);
            log.warn("search keyword route timed out after {}ms", properties.getKeywordTimeoutMs());
            return List.of();
        } catch (ExecutionException ex) {
            rethrowUnchecked(ex.getCause());
            return List.of();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            keywordFuture.cancel(true);
            return List.of();
        }
    }

    private void recordDegradation(String reason, Throwable cause) {
        log.warn("search vector route degraded to pg_trgm keyword fallback reason={} timeoutMs={} cause={}",
                reason, properties.getVectorTimeoutMs(),
                cause == null ? "unknown" : cause.getClass().getSimpleName());
        if (meterRegistry != null) {
            meterRegistry.counter("rag.search.degraded", "reason", reason).increment();
        }
    }

    private static String classifyVectorFailure(Throwable cause) {
        if (cause instanceof ApiException apiEx) {
            if (apiEx.errorCode() == ErrorCode.EMBEDDING_TIMEOUT) {
                return "VECTOR_TIMEOUT";
            }
            if (apiEx.errorCode() == ErrorCode.EMBEDDING_UNAVAILABLE) {
                return "EMBEDDING_UNAVAILABLE";
            }
        }
        return "VECTOR_ERROR";
    }

    private static void rethrowUnchecked(Throwable cause) {
        if (cause instanceof RuntimeException runtimeEx) {
            throw runtimeEx;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        throw ApiException.dbUnavailable();
    }

    private record RouteOutcome(
            List<SearchCandidate> vectorCandidates,
            List<SearchCandidate> keywordCandidates,
            boolean degraded,
            String degradedReason) {
    }

    private AbstainDiagnostics diagnostics(AbstainDecision decision) {
        AbstainProperties config = properties.getAbstain();
        return new AbstainDiagnostics(
                decision.topScore(),
                decision.secondScore(),
                decision.scoreGap(),
                decision.candidateCount(),
                decision.denseCount(),
                config.getMinTopScore(),
                config.getHighConfidenceTopScore(),
                config.getMinDenseCandidates(),
                config.getMinScoreGap(),
                config.isEnabled(),
                decision.reason().name(),
                decision.candidateScores());
    }

    private float[] embedQuery(String query) {
        return queryVectorProvider.embedQuery(query);
    }

    /**
     * Cosine similarity is only defined for candidates returned by the vector route. A fused
     * candidate that only the keyword route found has no semantic evidence, so it is simply
     * absent from this map (the reranker then contributes {@code 0} for it).
     */
    private static Map<UUID, Double> cosineByChunkId(List<SearchCandidate> vectorCandidates) {
        if (vectorCandidates == null || vectorCandidates.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Double> scores = new HashMap<>(vectorCandidates.size());
        for (SearchCandidate candidate : vectorCandidates) {
            if (candidate != null && candidate.chunkId() != null) {
                scores.put(candidate.chunkId(), candidate.routeScore());
            }
        }
        return scores;
    }

    private static SearchResultItem toResponse(CandidateReranker.Result result, Double rerankScore) {
        SearchCandidate candidate = result.candidate();
        return new SearchResultItem(
                candidate.chunkId().toString(),
                candidate.docId().toString(),
                candidate.docKey(),
                candidate.docVersion(),
                candidate.docStatus(),
                candidate.effectiveFrom(),
                candidate.effectiveTo(),
                candidate.title(),
                candidate.clauseId(),
                candidate.clausePath(),
                candidate.pageNo(),
                candidate.pageEnd(),
                result.rrfScore(),
                rerankScore,
                truncate(candidate.content()),
                CitationFormatter.format(candidate));
    }

    static String truncate(String content) {
        if (content == null) {
            return null;
        }
        if (content.length() <= MAX_CONTENT_CHARS) {
            return content;
        }
        return content.substring(0, MAX_CONTENT_CHARS) + "…";
    }
}
