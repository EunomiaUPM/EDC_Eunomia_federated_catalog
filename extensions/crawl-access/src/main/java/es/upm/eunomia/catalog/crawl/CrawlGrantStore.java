package es.upm.eunomia.catalog.crawl;

import java.util.Optional;

/** The catalog's crawl grants, shared by every replica; writes are conditional on the version read, so one of them runs each. */
public interface CrawlGrantStore {

    Optional<CrawlGrant> find(String participantContextId, String did);

    /** The grant whose callback URL ends in {@code callbackId}. */
    Optional<CrawlGrant> findByCallbackId(String callbackId);

    /** Stores a new grant ({@code current} null) or replaces {@code current}; empty if it changed meanwhile. */
    Optional<CrawlGrant> save(CrawlGrant current, CrawlGrant next);

    void delete(String participantContextId, String did);
}
