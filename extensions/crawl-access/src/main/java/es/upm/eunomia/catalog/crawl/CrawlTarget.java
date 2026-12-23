package es.upm.eunomia.catalog.crawl;

import es.upm.eunomia.catalog.common.Urls;

/** An agent to crawl: its DID, where its gate is looked up and the DSP endpoint access is asked for. */
public record CrawlTarget(String participantContextId, String did, String baseUrl, String dspUrl) {

    public CrawlTarget {
        dspUrl = Urls.trimSlash(dspUrl);
    }
}
