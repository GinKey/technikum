package ru.nspk.technikum.demo.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.StubMapping;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.jupiter.api.*;
import ru.nspk.technikum.demo.models.Client;
import ru.nspk.technikum.demo.models.Order;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Домашнее задание
 * Поднять wiremock с дефолтной конфигурацией, где по запросу с низким приоритетом будет отдаваться информация по определенному клиенту.
 * В рамках теста переопределить ответ на тот же запрос, получить новые данные и удалить переопределенный ответ после завершения
 *
 * Шаги
 * Wiremock поднят и работает.
 * В тесте запрашиваем из мока информацию по запросу GET /client/123 и получаем предустановленную информацию (имя, фамилия, день рождения, история заказов).
 * У пользователя изначально более 5 заказов, нашим методом возвращается скидка 10%.
 * Переопределяем в моке кол-во заказов пользователя на 1 и скидка будет отсутствовать. Убеждаемся в этом.
 * Удаляем заглушку с 1 заказом пользователя. У пользователя вернется скидка 10%
 */
@TestMethodOrder(MethodOrderer.DisplayName.class)
public class SaleTest {

    private WireMockServer wireMockServer;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private OkHttpClient http;

    @BeforeEach
    void setUp() throws Exception {
        // WireMock in-memory на 8080
        wireMockServer = new WireMockServer(8080);
        wireMockServer.start();
        configureFor("localhost", 8080);

        http = new OkHttpClient.Builder()
                .readTimeout(5, TimeUnit.SECONDS)
                .build();

        // ДЕФОЛТНЫЙ СТАБ: /client/123 → 6 заказов (скидка 10%), низкий приоритет
        Client defaultClient = new Client(
                123, "Andrey", "Zharov", "10-10-2000",
                List.of(new Order(101), new Order(102), new Order(103),
                        new Order(104), new Order(105), new Order(106))
        );

        wireMockServer.stubFor(get(urlEqualTo("/client/123"))
                .atPriority(9999) // низкий приоритет
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(defaultClient))));

        System.out.println("[BeforeEach] WireMock поднят. Дефолтный стаб /client/123 (priority=9999) зарегистрирован.");
    }

    @AfterEach
    void tearDown() {
        try {
            var unmatched = wireMockServer.findUnmatchedRequests();
            if (unmatched != null && !unmatched.getRequests().isEmpty()) {
                System.out.println("[AfterEach] Запрос без совпадения: " + unmatched.getRequests().size());
                unmatched.getRequests().forEach(r -> System.out.println("  -> " + r.getUrl()));
            }
        } catch (Exception ignore) {}

        wireMockServer.resetAll();
        wireMockServer.stop();
        System.out.println("[AfterEach] WireMock остановлен и очищен.");
    }

    @Test
    @DisplayName("Базовый сценарий: дефолт → override (1 заказ) → remove override")
    void getDiscountTest() throws Exception {
        // 1) Дефолтный ответ: 6 заказов → скидка 10%
        int discountDefault = getDiscount(123);
        System.out.println("Дефолтный ответ. Скидка: " + discountDefault + "%");
        assertThat("Ожидалась скидка 10% при >=5 заказах", discountDefault, equalTo(10));

        // 2) Переопределяем стаб на тот же URL с более высоким приоритетом: 1 заказ → скидка 0%
        Client oneOrder = new Client(
                123, "Andrey", "Zharov", "10-10-2000",
                List.of(new Order(201))
        );

        StubMapping overrideStub = wireMockServer.stubFor(get(urlEqualTo("/client/123"))
                .atPriority(1) // высокий приоритет
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(objectMapper.writeValueAsString(oneOrder))));

        int discountOverride = getDiscount(123);
        System.out.println("Переопределённый ответ. Скидка: " + discountOverride + "%");
        assertThat("Ожидалась скидка 0% при 1 заказе", discountOverride, equalTo(0));

        // 3) Удаляем переопределённый стаб → снова должен сработать дефолтный (10%)
        wireMockServer.removeStub(overrideStub);

        int discountAfterRemove = getDiscount(123);
        System.out.println("После удаления override. Скидка: " + discountAfterRemove + "%");
        assertThat("После удаления override снова 10%", discountAfterRemove, equalTo(10));
    }

    // Выполняет GET к WireMock и считает скидку: 10% если заказов >= 5, иначе 0%.
    private int getDiscount(int id) throws IOException {
        String url = "http://localhost:8080/client/" + id;
        Request request = new Request.Builder().url(url).get().build();

        try (Response response = http.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            String body = new String(response.body().bytes(), StandardCharsets.UTF_8);
            Client client = objectMapper.readValue(body, Client.class);
            int orders = (client.getOrders() == null) ? 0 : client.getOrders().size();
            return orders >= 5 ? 10 : 0;
        }
    }
}
