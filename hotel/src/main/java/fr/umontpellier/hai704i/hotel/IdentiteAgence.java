package fr.umontpellier.hai704i.hotel;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

/**
 * Le « vigile » de l'hôtel (A3.1.1) : lit agence-id et agence-secret dans les métadonnées de chaque appel,
 * avant qu'il n'atteigne le service. Inconnue ou secret faux : UNAUTHENTICATED, le service n'est jamais appelé.
 * Reconnue : son identifiant et son contrat de partenaire sont rangés dans le Context gRPC de l'appel, où le
 * service les lit sans rien revérifier (C1).
 */
@Component
@GlobalServerInterceptor
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class IdentiteAgence implements ServerInterceptor {

    static final Metadata.Key<String> AGENCE_ID = Metadata.Key.of("agence-id", Metadata.ASCII_STRING_MARSHALLER);
    static final Metadata.Key<String> AGENCE_SECRET = Metadata.Key.of("agence-secret", Metadata.ASCII_STRING_MARSHALLER);

    /** L'agence authentifiée de l'appel en cours. */
    static final Context.Key<String> AGENCE = Context.key("agence");
    static final Context.Key<Partenaires.Partenaire> PARTENAIRE = Context.key("partenaire");

    private final Partenaires partenaires;

    IdentiteAgence(Partenaires partenaires) {
        this.partenaires = partenaires;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> appel, Metadata entetes,
                                                         ServerCallHandler<Q, R> suite) {
        // La réflexion (Postman) et la santé restent ouvertes : elles ne disent rien des prix ni des réservations.
        String service = appel.getMethodDescriptor().getServiceName();
        if (service != null && (service.startsWith("grpc.reflection.") || service.startsWith("grpc.health."))) {
            return suite.startCall(appel, entetes);
        }

        String id = entetes.get(AGENCE_ID);
        String secret = entetes.get(AGENCE_SECRET);
        var partenaire = id == null ? null : partenaires.agences().get(id);
        if (partenaire == null || secret == null || !memeSecret(partenaire.secret(), secret)) {
            // Même réponse pour « agence inconnue » et « secret faux » : ne pas dire lequel des deux est juste.
            appel.close(Status.UNAUTHENTICATED.withDescription(
                    "métadonnées agence-id et agence-secret absentes ou invalides"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        return Contexts.interceptCall(Context.current().withValues(AGENCE, id, PARTENAIRE, partenaire), appel, entetes, suite);
    }

    /** Comparaison en temps constant : la durée ne révèle pas combien de caractères sont justes. */
    private static boolean memeSecret(String attendu, String recu) {
        return attendu != null && MessageDigest.isEqual(
                attendu.getBytes(StandardCharsets.UTF_8), recu.getBytes(StandardCharsets.UTF_8));
    }
}
