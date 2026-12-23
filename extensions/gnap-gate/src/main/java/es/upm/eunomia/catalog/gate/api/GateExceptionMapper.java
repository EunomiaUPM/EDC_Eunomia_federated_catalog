package es.upm.eunomia.catalog.gate.api;

import es.upm.eunomia.catalog.gate.GateException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

/** What the gate refuses, as a GNAP error. */
public class GateExceptionMapper implements ExceptionMapper<GateException> {

    @Override
    public Response toResponse(GateException refusal) {
        return Answers.json(refusal.status(), refusal.body());
    }
}
