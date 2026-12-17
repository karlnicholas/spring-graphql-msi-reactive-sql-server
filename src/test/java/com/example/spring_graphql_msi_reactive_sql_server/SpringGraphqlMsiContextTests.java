package com.example.spring_graphql_msi_reactive_sql_server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies locally (without Azure or a live socket) that Spring Boot wires
 * {@code r2dbc-mssql} in {@code ActiveDirectoryManagedIdentity} mode with
 * {@code r2dbc-pool}, exposes GraphQL schema printing, and serves non-DB diagnostics.
 */
@SpringBootTest(
	webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
	properties = "app.schema.init=false"
)
@AutoConfigureWebTestClient
class SpringGraphqlMsiContextTests {

	@Autowired
	private WebTestClient client;

	@Test
	void contextWiresManagedIdentityPoolAndGraphqlSchema() {
		client.get()
			.uri("/diagnostics/env")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.authMode").isEqualTo("ActiveDirectoryManagedIdentity")
			.jsonPath("$.identityType").isNotEmpty()
			.jsonPath("$.endpointMode").isNotEmpty();

		client.get()
			.uri("/diagnostics/pool")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.pooled").isEqualTo(true)
			.jsonPath("$.maxAllocatedSize").isEqualTo(4);

		client.get()
			.uri("/diagnostics/performance")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.enabled").isEqualTo(true)
			.jsonPath("$.activities").isMap();

		client.get()
			.uri("/graphql/schema")
			.exchange()
			.expectStatus().isOk()
			.expectBody(String.class)
			.value(schema -> {
				assertThat(schema).contains("type Query");
				assertThat(schema).contains("type Mutation");
				assertThat(schema).contains("type Subscription");
			});
	}

}
