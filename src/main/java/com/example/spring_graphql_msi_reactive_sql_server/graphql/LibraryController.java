package com.example.spring_graphql_msi_reactive_sql_server.graphql;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.example.spring_graphql_msi_reactive_sql_server.catalog.Author;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.AuthorInput;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.Book;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.BookInput;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.LibraryService;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.Review;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.ReviewInput;

import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * GraphQL entry points. Nested lists and parent objects use {@link BatchMapping}
 * so a query for many books issues one author SELECT and one review SELECT,
 * instead of one SELECT per book.
 * <p>
 * A missing id on a query is null. A missing id on a mutation is an error.
 */
@Controller
public class LibraryController {

	private final LibraryService library;

	public LibraryController(LibraryService library) {
		this.library = library;
	}

	@QueryMapping
	public Flux<Author> authors() {
		return library.authors();
	}

	@QueryMapping
	public Mono<Author> author(@Argument Long id) {
		return library.author(id);
	}

	@QueryMapping
	public Flux<Book> books(@Argument Long authorId, @Argument String titleContains) {
		return library.books(authorId, titleContains);
	}

	@QueryMapping
	public Mono<Book> book(@Argument Long id) {
		return library.book(id);
	}

	@MutationMapping
	public Mono<Author> createAuthor(@Argument AuthorInput input) {
		return library.createAuthor(input);
	}

	@MutationMapping
	public Mono<Author> updateAuthor(@Argument Long id, @Argument AuthorInput input) {
		return library.updateAuthor(id, input);
	}

	@MutationMapping
	public Mono<Boolean> deleteAuthor(@Argument Long id) {
		return library.deleteAuthor(id);
	}

	@MutationMapping
	public Mono<Book> createBook(@Argument BookInput input) {
		return library.createBook(input);
	}

	@MutationMapping
	public Mono<Book> updateBook(@Argument Long id, @Argument BookInput input) {
		return library.updateBook(id, input);
	}

	@MutationMapping
	public Mono<Boolean> deleteBook(@Argument Long id) {
		return library.deleteBook(id);
	}

	@MutationMapping
	public Mono<Review> createReview(@Argument ReviewInput input) {
		return library.createReview(input);
	}

	@MutationMapping
	public Mono<Boolean> deleteReview(@Argument Long id) {
		return library.deleteReview(id);
	}

	@SubscriptionMapping
	public Flux<Review> reviewAdded(@Argument Long bookId) {
		return library.reviewAdded(bookId);
	}

	@BatchMapping(typeName = "Author", field = "books")
	public Mono<Map<Author, List<Book>>> authorBooks(List<Author> authors) {
		List<Long> ids = authors.stream().map(Author::id).toList();
		return library.booksByAuthorIds(ids)
				.collect(Collectors.groupingBy(Book::authorId))
				.map(byAuthor -> mapEach(authors, author -> byAuthor.getOrDefault(author.id(), List.of())));
	}

	@BatchMapping(typeName = "Book", field = "author")
	public Mono<Map<Book, Author>> bookAuthor(List<Book> books) {
		List<Long> ids = books.stream().map(Book::authorId).distinct().toList();
		return library.authorsByIds(ids)
				.collectMap(Author::id)
				.map(byId -> {
					Map<Book, Author> result = new LinkedHashMap<>();
					for (Book book : books) {
						Author author = byId.get(book.authorId());
						if (author != null) {
							result.put(book, author);
						}
					}
					return result;
				});
	}

	@BatchMapping(typeName = "Book", field = "reviews")
	public Mono<Map<Book, List<Review>>> bookReviews(List<Book> books) {
		List<Long> ids = books.stream().map(Book::id).toList();
		return library.reviewsByBookIds(ids)
				.collect(Collectors.groupingBy(Review::bookId))
				.map(byBook -> mapEach(books, book -> byBook.getOrDefault(book.id(), List.of())));
	}

	@BatchMapping(typeName = "Review", field = "book")
	public Mono<Map<Review, Book>> reviewBook(List<Review> reviews) {
		List<Long> ids = reviews.stream().map(Review::bookId).distinct().toList();
		return library.booksByIds(ids)
				.collectMap(Book::id)
				.map(byId -> {
					Map<Review, Book> result = new LinkedHashMap<>();
					for (Review review : reviews) {
						Book book = byId.get(review.bookId());
						if (book != null) {
							result.put(review, book);
						}
					}
					return result;
				});
	}

	private static <S, T> Map<S, T> mapEach(List<S> sources, Function<S, T> value) {
		Map<S, T> result = new LinkedHashMap<>();
		for (S source : sources) {
			result.put(source, value.apply(source));
		}
		return result;
	}
}
