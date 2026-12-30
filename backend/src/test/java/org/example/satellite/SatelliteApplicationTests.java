package org.example.satellite;


import org.example.satellite.common.DictionaryManager;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@MockBean(DictionaryManager.class)
class SatelliteApplicationTests {
    @Test
    void contextLoads() {

    }

}
