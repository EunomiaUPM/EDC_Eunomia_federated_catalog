package es.upm.eunomia.catalog.gate;

import es.upm.eunomia.catalog.gate.oid4vp.PresentationRequests;
import es.upm.eunomia.catalog.gate.oid4vp.PresentationVerifier;
import es.upm.eunomia.catalog.gate.oid4vp.StatusListChecker;
import es.upm.eunomia.catalog.gnap.httpsig.HttpSigVerifier;
import es.upm.eunomia.catalog.spi.CatalogIdentity;
import es.upm.eunomia.catalog.spi.EnrollmentLifecycle;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.transaction.spi.TransactionContext;

import java.time.Clock;
import java.util.concurrent.Executor;

/** The gate put together: one service per thing it does, sharing the same store, clock and rules. */
public record GateServices(GrantRequestService requests, PresentationService presentations, ContinuationService continuations,
                           TokenManagementService tokens, ReadAccess readAccess, GrantRevalidation revalidation) {

    /** What the gate needs from outside. {@code executor} runs what an agent should not wait for. */
    public record Dependencies(GateGrantStore grants, EnrollmentLifecycle enrollments, CatalogIdentity identity,
                               HttpSigVerifier signatures, PresentationVerifier presentations, StatusListChecker statusLists,
                               EdcHttpClient http, TransactionContext transactions, Executor executor, Monitor monitor, Clock clock) {
    }

    /** Wires the services. An agent thrown out by the operator loses its enrollment grant with them. */
    public static GateServices compose(Dependencies with, GateEndpoints endpoints, GateSettings settings) {
        var grants = with.grants();
        var clock = with.clock();
        var monitor = with.monitor();
        var accesses = new AccessPolicy(endpoints);
        var presentationRequests = new PresentationRequests(with.identity(), clock);
        var responses = new GrantResponses(endpoints, accesses, presentationRequests::clientId);
        var authentication = new ClientAuthentication(with.signatures());
        var issuer = new TokenIssuer(settings.accessLifetime());
        var standing = new GrantStanding(settings.statusGrace(), clock);
        var revocation = new GrantRevocation(grants, with.enrollments(), standing, monitor, clock);
        with.enrollments().onOperatorWithdrawal(revocation::revoke);

        return new GateServices(
                new GrantRequestService(grants, with.identity(), authentication, accesses, responses, endpoints, settings, monitor, clock),
                new PresentationService(grants, presentationRequests, with.presentations(), new FinishPush(with.http(), monitor),
                        endpoints, settings, monitor, clock),
                new ContinuationService(grants, with.enrollments(), authentication, accesses, issuer, responses, endpoints, settings,
                        with.transactions(), with.executor(), monitor, clock),
                new TokenManagementService(grants, authentication, issuer, standing, revocation, responses, endpoints, clock),
                new ReadAccess(grants, standing, clock),
                new GrantRevalidation(grants, with.statusLists(), standing, revocation, monitor, clock));
    }
}
