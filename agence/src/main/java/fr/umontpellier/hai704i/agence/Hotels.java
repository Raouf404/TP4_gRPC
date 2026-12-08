package fr.umontpellier.hai704i.agence;

import fr.umontpellier.hai704i.agence.grpc.HotelGrpc;
import java.util.List;

record Hotels(List<HotelGrpc> liste) implements AutoCloseable {
    @Override
    public void close() {
        liste.forEach(HotelGrpc::close);
    }
}
