package com.v1.paymenthub;

import org.apache.camel.spring.boot.CamelAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@EnableAutoConfiguration(exclude = CamelAutoConfiguration.class)
class PaymenthubApplicationTests {

	@Test
	void contextLoads() {
	}
}