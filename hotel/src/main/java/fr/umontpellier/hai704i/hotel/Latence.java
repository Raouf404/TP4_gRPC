package fr.umontpellier.hai704i.hotel;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

@Component
@GlobalServerInterceptor
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class Latence implements ServerInterceptor {
    private final Duration latence;

    Latence(@Value("${hotel.latence:0s}") Duration latence) {
        this.latence = latence;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> appel, Metadata entetes,
                                                         ServerCallHandler<Q, R> suite) {
        try {
            Thread.sleep(latence.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return suite.startCall(appel, entetes);
    }
}
