package fr.umontpellier.hai704i.agence.grpc;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.ForwardingServerCall.SimpleForwardingServerCall;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

/**
 * C1 : journalise chaque appel avec son identifiant de corrélation et le temps qui reste avant sa deadline.
 * L'identifiant est rangé dans le Context gRPC, d'où il repart vers les hôtels.
 */
@Component
@GlobalServerInterceptor
@Order(Ordered.HIGHEST_PRECEDENCE)
public class Correlation implements ServerInterceptor {

    static final Metadata.Key<String> ENTETE = Metadata.Key.of("correlation-id", Metadata.ASCII_STRING_MARSHALLER);
    /** L'identifiant de l'appel en cours, que HotelGrpc recopie vers les hôtels. */
    public static final Context.Key<String> ID = Context.key("correlation-id");
    private static final Logger JOURNAL = LoggerFactory.getLogger(Correlation.class);

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> appel, Metadata entetes,
                                                         ServerCallHandler<Q, R> suite) {
        if (appel.getMethodDescriptor().getServiceName().startsWith("grpc.")) {
            return suite.startCall(appel, entetes); // réflexion et santé : rien à suivre
        }
        // Absent (Postman) ou mal formé : on en crée un, pour ne rien écrire d'arbitraire dans le journal.
        String recu = entetes.get(ENTETE);
        String id = recu != null && recu.matches("[A-Za-z0-9-]{1,64}") ? recu : UUID.randomUUID().toString();
        String methode = appel.getMethodDescriptor().getBareMethodName();
        var deadline = Context.current().getDeadline();
        JOURNAL.info("[{}] agence reçoit {}, deadline : {}", id, methode,
                deadline == null ? "aucune" : "dans " + deadline.timeRemaining(TimeUnit.MILLISECONDS) + " ms");

        var trace = new SimpleForwardingServerCall<Q, R>(appel) {
            @Override
            public void close(Status statut, Metadata fin) {
                JOURNAL.info("[{}] agence termine {} : {}", id, methode, statut.getCode());
                super.close(statut, fin);
            }
        };
        return new SimpleForwardingServerCallListener<Q>(Contexts.interceptCall(Context.current().withValue(ID, id), trace, entetes, suite)) {
            @Override
            public void onCancel() {
                JOURNAL.info("[{}] agence : {} annulé (deadline expirée ou abandon de l'appelant)", id, methode);
                super.onCancel();
            }
        };
    }
}
