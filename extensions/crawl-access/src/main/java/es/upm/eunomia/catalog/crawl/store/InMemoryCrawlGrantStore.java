package es.upm.eunomia.catalog.crawl.store;

import es.upm.eunomia.catalog.common.store.InMemoryVersionedStore;
import es.upm.eunomia.catalog.crawl.CrawlGrant;
import es.upm.eunomia.catalog.crawl.CrawlGrantStore;

import java.util.List;
import java.util.Optional;

/** Crawl grants of a single replica, lost on restart. */
public class InMemoryCrawlGrantStore extends InMemoryVersionedStore<CrawlGrant> implements CrawlGrantStore {

    public InMemoryCrawlGrantStore() {
        super(grant -> key(grant.target().participantContextId(), grant.target().did()));
    }

    @Override
    public Optional<CrawlGrant> find(String participantContextId, String did) {
        return byKey(key(participantContextId, did));
    }

    @Override
    public Optional<CrawlGrant> findByCallbackId(String callbackId) {
        return firstMatching(grant -> grant.interaction().callbackId().equals(callbackId));
    }

    @Override
    public void delete(String participantContextId, String did) {
        remove(key(participantContextId, did));
    }

    private static Object key(String participantContextId, String did) {
        return List.of(participantContextId, did);
    }
}
