package com.example.spring_graphql_msi_reactive_sql_server;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Remote end-to-end verification against an instance deployed to Azure with
 * Managed Identity enabled. Run from your workstation:
 *
 * <pre>
 * mvnw test -Dtest=DeployedGraphqlMsiSmokeTests -Dapp.baseUrl=https://&lt;your-app-host&gt;
 * </pre>
 */
@EnabledIfSystemProperty(named = "app.baseUrl", matches = "https?://.+")
class DeployedGraphqlMsiSmokeTests {

	private final String baseUrl = stripTrailingSlash(System.getProperty("app.baseUrl"));

	private final WebTestClient webClient = WebTestClient.bindToServer()
		.baseUrl(baseUrl)
		.responseTimeout(Duration.ofSeconds(90))
		.build();

	private final HttpGraphQlTester graphQl = HttpGraphQlTester.create(
		WebTestClient.bindToServer()
			.baseUrl(baseUrl + "/graphql")
			.responseTimeout(Duration.ofSeconds(90))
			.build());

	@Test
	void verifiesManagedIdentityDiagnosticsActuatorAndGraphqlCrud() {
		webClient.get()
			.uri("/diagnostics/env")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.authMode").isEqualTo("ActiveDirectoryManagedIdentity");

		webClient.get()
			.uri("/actuator/health")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.status").isEqualTo("UP");

		webClient.get()
			.uri("/diagnostics/db")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.authMode").isEqualTo("ActiveDirectoryManagedIdentity")
			.jsonPath("$.principal").isNotEmpty()
			.jsonPath("$.databaseName").isNotEmpty()
			.jsonPath("$.spid").isNumber();

		// Verify seed catalog and @BatchMapping resolution
		graphQl.document("""
				query {
				  book(id: "1") {
				    title
				    publishedYear
				    author { firstName lastName }
				    reviews { reviewer rating createdAt }
				  }
				}
				""")
			.execute()
			.errors()
			.verify()
			.path("book.title").entity(String.class).isEqualTo("A Wizard of Earthsea")
			.path("book.author.lastName").entity(String.class).isEqualTo("Le Guin")
			.path("book.reviews[0].reviewer").entity(String.class).isEqualTo("Avery Chen");

		String suffix = Long.toUnsignedString(System.nanoTime());
		String authorId = null;
		String bookId = null;
		String reviewId = null;

		try {
			authorId = graphQl.document("""
					mutation ($input: AuthorInput!) {
					  createAuthor(input: $input) { id firstName lastName }
					}
					""")
				.variable("input", Map.of("firstName", "MsiSmoke", "lastName", "Author" + suffix))
				.execute()
				.errors()
				.verify()
				.path("createAuthor.id")
				.entity(String.class)
				.get();

			Map<String, Object> bookInput = new HashMap<>();
			bookInput.put("title", "MsiSmoke Book " + suffix);
			bookInput.put("isbn", null);
			bookInput.put("publishedYear", 2026);
			bookInput.put("authorId", authorId);

			bookId = graphQl.document("""
					mutation ($input: BookInput!) {
					  createBook(input: $input) { id title }
					}
					""")
				.variable("input", bookInput)
				.execute()
				.errors()
				.verify()
				.path("createBook.id")
				.entity(String.class)
				.get();

			Map<String, Object> updatedBook = new HashMap<>();
			updatedBook.put("title", "MsiSmoke Updated " + suffix);
			updatedBook.put("isbn", null);
			updatedBook.put("publishedYear", 2026);
			updatedBook.put("authorId", authorId);

			graphQl.document("""
					mutation ($id: ID!, $input: BookInput!) {
					  updateBook(id: $id, input: $input) { title }
					}
					""")
				.variable("id", bookId)
				.variable("input", updatedBook)
				.execute()
				.errors()
				.verify()
				.path("updateBook.title").entity(String.class).isEqualTo("MsiSmoke Updated " + suffix);

			reviewId = graphQl.document("""
					mutation ($input: ReviewInput!) {
					  createReview(input: $input) { id reviewer }
					}
					""")
				.variable("input", Map.of(
					"bookId", bookId,
					"reviewer", "MsiSmoke Reviewer",
					"rating", 5,
					"comment", "Verified over Azure Managed Identity."))
				.execute()
				.errors()
				.verify()
				.path("createReview.id")
				.entity(String.class)
				.get();

			graphQl.document("""
					query ($id: ID!) {
					  book(id: $id) {
					    title
					    author { lastName }
					    reviews { id reviewer }
					  }
					}
					""")
				.variable("id", bookId)
				.execute()
				.errors()
				.verify()
				.path("book.title").entity(String.class).isEqualTo("MsiSmoke Updated " + suffix)
				.path("book.author.lastName").entity(String.class).isEqualTo("Author" + suffix)
				.path("book.reviews[0].id").entity(String.class).isEqualTo(reviewId);

			delete("deleteReview", reviewId);
			reviewId = null;
			delete("deleteBook", bookId);
			bookId = null;
			delete("deleteAuthor", authorId);
			String deletedAuthorId = authorId;
			authorId = null;

			graphQl.document("query ($id: ID!) { author(id: $id) { id } }")
				.variable("id", deletedAuthorId)
				.execute()
				.errors()
				.verify()
				.path("author")
				.valueIsNull();
		}
		catch (AssertionError | RuntimeException failure) {
			cleanupQuietly("deleteReview", reviewId);
			cleanupQuietly("deleteBook", bookId);
			cleanupQuietly("deleteAuthor", authorId);
			throw failure;
		}

		webClient.get()
			.uri("/diagnostics/pool")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.pooled").isEqualTo(true);

		webClient.get()
			.uri("/actuator/metrics/r2dbc.pool.acquired")
			.exchange()
			.expectStatus().isOk();

		webClient.get()
			.uri("/diagnostics/performance")
			.exchange()
			.expectStatus().isOk()
			.expectBody()
			.jsonPath("$.enabled").isEqualTo(true)
			.jsonPath("$.activities.CONNECTION.count").isNumber()
			.jsonPath("$.activities.TOKEN_ACQUISITION.count").isNumber()
			.jsonPath("$.activities.STATEMENT_EXECUTE.count").isNumber();

		webClient.get()
			.uri("/actuator/metrics/r2dbc.mssql.connection")
			.exchange()
			.expectStatus().isOk();

		webClient.get()
			.uri("/actuator/metrics/r2dbc.mssql.token.acquisition")
			.exchange()
			.expectStatus().isOk();

		webClient.get()
			.uri("/actuator/metrics/r2dbc.mssql.statement.execute")
			.exchange()
			.expectStatus().isOk();
	}

	private void delete(String field, String id) {
		graphQl.document("mutation ($id: ID!) { " + field + "(id: $id) }")
			.variable("id", id)
			.execute()
			.errors()
			.verify()
			.path(field)
			.entity(Boolean.class)
			.isEqualTo(true);
	}

	private void cleanupQuietly(String field, String id) {
		if (id == null) {
			return;
		}
		try {
			graphQl.document("mutation ($id: ID!) { " + field + "(id: $id) }")
				.variable("id", id)
				.execute();
		}
		catch (RuntimeException ignored) {
			// Best-effort cleanup after a smoke-test failure.
		}
	}

	private static String stripTrailingSlash(String url) {
		return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
	}

}
