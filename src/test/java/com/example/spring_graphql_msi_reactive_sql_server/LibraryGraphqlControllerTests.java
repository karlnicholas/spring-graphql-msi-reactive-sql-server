package com.example.spring_graphql_msi_reactive_sql_server;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.example.spring_graphql_msi_reactive_sql_server.catalog.Author;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.AuthorInput;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.Book;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.BookInput;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.ConflictException;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.InvalidInputException;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.LibraryService;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.NotFoundException;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.Review;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.ReviewInput;
import com.example.spring_graphql_msi_reactive_sql_server.graphql.LibraryController;
import com.example.spring_graphql_msi_reactive_sql_server.graphql.LibraryExceptionHandler;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Offline GraphQL slice tests for {@link LibraryController} and {@link LibraryExceptionHandler}.
 */
@GraphQlTest(controllers = { LibraryController.class, LibraryExceptionHandler.class })
class LibraryGraphqlControllerTests {

	@Autowired
	private GraphQlTester graphQl;

	@MockitoBean
	private LibraryService libraryService;

	@Test
	void bookQueryResolvesNestedAuthorAndReviewsViaBatchMappings() {
		Author author = new Author(1L, "Ursula", "Le Guin");
		Book book = new Book(1L, "A Wizard of Earthsea", "9780547773742", 1968, 1L);
		Review review = new Review(1L, 1L, "Avery Chen", 5, "Great book.", "2026-01-15T15:00:00");

		when(libraryService.book(1L)).thenReturn(Mono.just(book));
		when(libraryService.authorsByIds(List.of(1L))).thenReturn(Flux.just(author));
		when(libraryService.reviewsByBookIds(List.of(1L))).thenReturn(Flux.just(review));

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
			.path("book.publishedYear").entity(Integer.class).isEqualTo(1968)
			.path("book.author.lastName").entity(String.class).isEqualTo("Le Guin")
			.path("book.reviews[0].reviewer").entity(String.class).isEqualTo("Avery Chen")
			.path("book.reviews[0].createdAt").entity(String.class).isEqualTo("2026-01-15T15:00:00");
	}

	@Test
	void authorQueryResolvesBooksViaBatchMapping() {
		Author author = new Author(1L, "Ursula", "Le Guin");
		Book first = new Book(1L, "A Wizard of Earthsea", "9780547773742", 1968, 1L);
		Book second = new Book(2L, "The Left Hand of Darkness", "9780441478125", 1969, 1L);

		when(libraryService.author(1L)).thenReturn(Mono.just(author));
		when(libraryService.booksByAuthorIds(List.of(1L))).thenReturn(Flux.just(first, second));

		graphQl.document("""
				query {
				  author(id: "1") { books { title } }
				}
				""")
			.execute()
			.errors()
			.verify()
			.path("author.books")
			.entityList(Object.class)
			.hasSize(2);
	}

	@Test
	void createsUpdatesAndDeletesCatalogRecords() {
		Author createdAuthor = new Author(3L, "Ada", "Lovelace");
		Book createdBook = new Book(4L, "Notes", "9780000000099", 1843, 3L);
		Review createdReview = new Review(4L, 4L, "Sam", 5, "Excellent.", "2026-01-15T16:00:00");

		when(libraryService.createAuthor(new AuthorInput("Ada", "Lovelace"))).thenReturn(Mono.just(createdAuthor));
		when(libraryService.createBook(new BookInput("Notes", "9780000000099", 1843, 3L)))
			.thenReturn(Mono.just(createdBook));
		when(libraryService.createReview(new ReviewInput(4L, "Sam", 5, "Excellent.")))
			.thenReturn(Mono.just(createdReview));
		when(libraryService.deleteReview(4L)).thenReturn(Mono.just(true));
		when(libraryService.deleteBook(4L)).thenReturn(Mono.just(true));
		when(libraryService.deleteAuthor(3L)).thenReturn(Mono.just(true));

		graphQl.document("""
				mutation ($input: AuthorInput!) {
				  createAuthor(input: $input) { id firstName lastName }
				}
				""")
			.variable("input", Map.of("firstName", "Ada", "lastName", "Lovelace"))
			.execute()
			.errors()
			.verify()
			.path("createAuthor.id").entity(String.class).isEqualTo("3");

		graphQl.document("""
				mutation ($input: BookInput!) {
				  createBook(input: $input) { id title }
				}
				""")
			.variable("input", Map.of(
				"title", "Notes",
				"isbn", "9780000000099",
				"publishedYear", 1843,
				"authorId", "3"))
			.execute()
			.errors()
			.verify()
			.path("createBook.id").entity(String.class).isEqualTo("4");

		graphQl.document("""
				mutation ($input: ReviewInput!) {
				  createReview(input: $input) { id reviewer }
				}
				""")
			.variable("input", Map.of(
				"bookId", "4",
				"reviewer", "Sam",
				"rating", 5,
				"comment", "Excellent."))
			.execute()
			.errors()
			.verify()
			.path("createReview.reviewer").entity(String.class).isEqualTo("Sam");

		graphQl.document("mutation { deleteReview(id: \"4\") }")
			.execute().errors().verify().path("deleteReview").entity(Boolean.class).isEqualTo(true);
		graphQl.document("mutation { deleteBook(id: \"4\") }")
			.execute().errors().verify().path("deleteBook").entity(Boolean.class).isEqualTo(true);
		graphQl.document("mutation { deleteAuthor(id: \"3\") }")
			.execute().errors().verify().path("deleteAuthor").entity(Boolean.class).isEqualTo(true);
	}

	@Test
	void mapsDomainAndDatabaseExceptionsToGraphQlErrors() {
		when(libraryService.deleteBook(999L))
			.thenReturn(Mono.error(new NotFoundException("Book 999 was not found.")));
		when(libraryService.deleteAuthor(1L))
			.thenReturn(Mono.error(new ConflictException("Author 1 still has books. Delete those books first.")));
		when(libraryService.createReview(any()))
			.thenReturn(Mono.error(new InvalidInputException("rating must be from 1 through 5.")));
		when(libraryService.createBook(any()))
			.thenReturn(Mono.error(new R2dbcDataIntegrityViolationException("duplicate key")));

		graphQl.document("mutation { deleteBook(id: \"999\") }")
			.execute()
			.errors()
			.expect(error -> error.getMessage() != null && error.getMessage().contains("was not found"))
			.verify()
			.path("deleteBook").valueIsNull();

		graphQl.document("mutation { deleteAuthor(id: \"1\") }")
			.execute()
			.errors()
			.expect(error -> error.getMessage() != null && error.getMessage().contains("still has books"))
			.verify()
			.path("deleteAuthor").valueIsNull();

		graphQl.document("""
				mutation ($input: ReviewInput!) {
				  createReview(input: $input) { id }
				}
				""")
			.variable("input", Map.of("bookId", "1", "reviewer", "Sam", "rating", 9, "comment", "Bad"))
			.execute()
			.errors()
			.expect(error -> error.getMessage() != null && error.getMessage().contains("rating must be"))
			.verify()
			.path("createReview").valueIsNull();

		graphQl.document("""
				mutation ($input: BookInput!) {
				  createBook(input: $input) { id }
				}
				""")
			.variable("input", Map.of("title", "Dup", "isbn", "9780547773742", "publishedYear", 1999, "authorId", "1"))
			.execute()
			.errors()
			.expect(error -> error.getMessage() != null && error.getMessage().contains("rejected"))
			.verify()
			.path("createBook").valueIsNull();
	}

	@Test
	void subscriptionStreamsReviews() {
		Review streamed = new Review(10L, 1L, "StreamUser", 5, "Live review.", "2026-01-15T17:00:00");
		when(libraryService.reviewAdded(eq(1L))).thenReturn(Flux.just(streamed));

		Flux<String> reviewers = graphQl.document("""
				subscription {
				  reviewAdded(bookId: "1") { reviewer }
				}
				""")
			.executeSubscription()
			.toFlux("reviewAdded.reviewer", String.class);

		StepVerifier.create(reviewers)
			.expectNext("StreamUser")
			.verifyComplete();
	}

}
