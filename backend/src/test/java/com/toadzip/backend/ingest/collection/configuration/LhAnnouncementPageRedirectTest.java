package com.toadzip.backend.ingest.collection.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class LhAnnouncementPageRedirectTest {

    @Test
    void LH_공고_페이지가_다른_화면으로_보내면_따라가지_않는다() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger followed = new AtomicInteger();
        server.createContext("/notice", exchange -> {
            exchange.getResponseHeaders().add("Location", "/elsewhere");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/elsewhere", exchange -> {
            followed.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            RestClient client = new ExternalDataIngestConfiguration()
                    .lhAnnouncementPageRestClient(RestClient.builder());

            int status = client.get().uri("http://127.0.0.1:" + server.getAddress().getPort() + "/notice")
                    .exchange((request, response) -> response.getStatusCode().value());

            assertThat(status).isEqualTo(302);
            assertThat(followed).hasValue(0);
        }
        finally {
            server.stop(0);
        }
    }
}
