package fr.umontpellier.hai704i.hotel;

import io.grpc.Status;
import io.grpc.StatusException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;

/**
 * Traduit toute exception que le service n'a pas prévue (tableau des statuts, A1.2) : UNAVAILABLE si la base est
 * injoignable, INTERNAL sinon. Sans lui, gRPC répondrait UNKNOWN. Le détail reste dans le journal de l'hôtel.
 */
@Component
class ErreursImprevues implements GrpcExceptionHandler {
    private static final Logger JOURNAL = LoggerFactory.getLogger(ErreursImprevues.class);

    @Override
    public StatusException handleException(Throwable e) {
        JOURNAL.error("exception imprévue", e);
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLTransientConnectionException || cause instanceof SQLNonTransientConnectionException) {
                return Status.UNAVAILABLE.withDescription("base de l'hôtel indisponible : réessayer plus tard").asException();
            }
        }
        return Status.INTERNAL.withDescription("erreur interne de l'hôtel").asException();
    }
}
