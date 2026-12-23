/**
 * The access the catalog crawls with (G2): the catalog as a GNAP client of the agents that enrolled.
 * <p>
 * A grant goes: {@link es.upm.eunomia.catalog.crawl.CrawlGrantRequester} asks the agent's gate, the wallet presents the
 * catalog's credential, the agent posts the outcome to {@link es.upm.eunomia.catalog.crawl.CrawlCallbackController},
 * and {@link es.upm.eunomia.catalog.crawl.CrawlGrantCallback} checks it and collects the token. From then on
 * {@link es.upm.eunomia.catalog.crawl.CrawlTokenSource} gives the token to EDC's crawler, through
 * {@link es.upm.eunomia.catalog.crawl.CrawlIdentityService}, and rotates it before it expires.
 * <p>
 * The participant registry starts and drops grants through {@link es.upm.eunomia.catalog.spi.CrawlAccess}; it never sees
 * a token.
 */
package es.upm.eunomia.catalog.crawl;
