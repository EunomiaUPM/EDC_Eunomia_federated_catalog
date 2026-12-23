/**
 * The HTTP face of the gate, on the public context and on the paths a ds-protocol agent serves its own at: the GNAP
 * endpoints, the wallet's, the DID document that announces them and the federated catalog they protect. Nothing is
 * decided here; a {@link es.upm.eunomia.catalog.gate.GateException} becomes its answer in
 * {@link es.upm.eunomia.catalog.gate.api.GateExceptionMapper}.
 */
package es.upm.eunomia.catalog.gate.api;
