package com.example.spring_graphql_msi_reactive_sql_server.catalog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Catalog rules in front of {@link LibraryRepository}. Write methods are transactional
 * so a check and the following insert or delete commit or roll back together.
 * A foreign key is still the last guard when two requests race.
 */
@Service
public class LibraryService {

	private static final int NAME_MAX = 80;
	private static final int TITLE_MAX = 200;
	private static final int COMMENT_MAX = 1000;

	private final LibraryRepository repository;

	/**
	 * Live reviews for subscribers connected to this process. A second instance does not
	 * see these events. {@code directBestEffort} drops an event when a subscriber is not
	 * ready, which is acceptable for this demo.
	 */
	private final Sinks.Many<Review> reviewEvents = Sinks.many().multicast().directBestEffort();

	public LibraryService(LibraryRepository repository) {
		this.repository = repository;
	}

	public Flux<Author> authors() {
		return repository.findAuthors();
	}

	public Mono<Author> author(long id) {
		return repository.findAuthor(id);
	}

	public Flux<Author> authorsByIds(Iterable<Long> ids) {
		return repository.findAuthorsByIds(asList(ids));
	}

	public Flux<Book> books(Long authorId, String titleContains) {
		String filter = null;
		if (titleContains != null && !titleContains.isBlank()) {
			filter = titleContains.trim();
			if (filter.length() > TITLE_MAX) {
				return Flux.error(new InvalidInputException("titleContains must be 200 characters or less."));
			}
		}
		return repository.findBooks(authorId, filter);
	}

	public Mono<Book> book(long id) {
		return repository.findBook(id);
	}

	public Flux<Book> booksByIds(Iterable<Long> ids) {
		return repository.findBooksByIds(asList(ids));
	}

	public Flux<Book> booksByAuthorIds(Iterable<Long> authorIds) {
		return repository.findBooksByAuthorIds(asList(authorIds));
	}

	public Flux<Review> reviewsByBookIds(Iterable<Long> bookIds) {
		return repository.findReviewsByBookIds(asList(bookIds));
	}

	/**
	 * Reviews inserted after the caller subscribes. {@code bookId} null passes every review.
	 */
	public Flux<Review> reviewAdded(Long bookId) {
		Flux<Review> events = reviewEvents.asFlux();
		if (bookId == null) {
			return events;
		}
		return events.filter(review -> bookId.equals(review.bookId()));
	}

	@Transactional
	public Mono<Author> createAuthor(AuthorInput input) {
		String firstName = requiredText(input.firstName(), "firstName", NAME_MAX);
		String lastName = requiredText(input.lastName(), "lastName", NAME_MAX);
		return repository.insertAuthor(firstName, lastName);
	}

	@Transactional
	public Mono<Author> updateAuthor(long id, AuthorInput input) {
		String firstName = requiredText(input.firstName(), "firstName", NAME_MAX);
		String lastName = requiredText(input.lastName(), "lastName", NAME_MAX);
		return repository.updateAuthor(id, firstName, lastName)
				.switchIfEmpty(Mono.error(new NotFoundException("Author " + id + " was not found.")));
	}

	@Transactional
	public Mono<Boolean> deleteAuthor(long id) {
		return repository.countBooksByAuthor(id)
				.flatMap(count -> {
					if (count > 0) {
						return Mono.error(new ConflictException(
								"Author " + id + " still has books. Delete those books first."));
					}
					return repository.deleteAuthor(id);
				})
				.flatMap(rows -> deleted(rows, "Author " + id + " was not found."));
	}

	@Transactional
	public Mono<Book> createBook(BookInput input) {
		String title = requiredText(input.title(), "title", TITLE_MAX);
		String isbn = optionalIsbn(input.isbn());
		int publishedYear = publishedYear(input.publishedYear());
		long authorId = requiredId(input.authorId(), "authorId");
		return repository.findAuthor(authorId)
				.switchIfEmpty(Mono.error(new NotFoundException("Author " + authorId + " was not found.")))
				.then(repository.insertBook(title, isbn, publishedYear, authorId));
	}

	@Transactional
	public Mono<Book> updateBook(long id, BookInput input) {
		String title = requiredText(input.title(), "title", TITLE_MAX);
		String isbn = optionalIsbn(input.isbn());
		int publishedYear = publishedYear(input.publishedYear());
		long authorId = requiredId(input.authorId(), "authorId");
		return repository.findAuthor(authorId)
				.switchIfEmpty(Mono.error(new NotFoundException("Author " + authorId + " was not found.")))
				.then(repository.updateBook(id, title, isbn, publishedYear, authorId))
				.switchIfEmpty(Mono.error(new NotFoundException("Book " + id + " was not found.")));
	}

	@Transactional
	public Mono<Boolean> deleteBook(long id) {
		return repository.deleteBook(id)
				.flatMap(rows -> deleted(rows, "Book " + id + " was not found."));
	}

	@Transactional
	public Mono<Review> createReview(ReviewInput input) {
		long bookId = requiredId(input.bookId(), "bookId");
		String reviewer = requiredText(input.reviewer(), "reviewer", NAME_MAX);
		int rating = rating(input.rating());
		String comment = requiredText(input.comment(), "comment", COMMENT_MAX);
		return repository.findBook(bookId)
				.switchIfEmpty(Mono.error(new NotFoundException("Book " + bookId + " was not found.")))
				.then(repository.insertReview(bookId, reviewer, rating, comment))
				// The payload is the inserted row. A subscriber can see it just before this transaction commits.
				.doOnNext(reviewEvents::tryEmitNext);
	}

	@Transactional
	public Mono<Boolean> deleteReview(long id) {
		return repository.deleteReview(id)
				.flatMap(rows -> deleted(rows, "Review " + id + " was not found."));
	}

	private static Mono<Boolean> deleted(long rows, String missingMessage) {
		if (rows == 0) {
			return Mono.error(new NotFoundException(missingMessage));
		}
		return Mono.just(true);
	}

	private static String requiredText(String value, String field, int max) {
		if (value == null || value.isBlank()) {
			throw new InvalidInputException(field + " is required.");
		}
		String trimmed = value.trim();
		if (trimmed.length() > max) {
			throw new InvalidInputException(field + " must be " + max + " characters or less.");
		}
		return trimmed;
	}

	private static String optionalIsbn(String isbn) {
		if (isbn == null || isbn.isBlank()) {
			return null;
		}
		String trimmed = isbn.trim();
		if (trimmed.length() < 10 || trimmed.length() > 17) {
			throw new InvalidInputException("isbn must be 10 to 17 characters, or omitted.");
		}
		return trimmed;
	}

	private static int publishedYear(Integer publishedYear) {
		if (publishedYear == null || publishedYear < 1 || publishedYear > 9999) {
			throw new InvalidInputException("publishedYear must be from 1 through 9999.");
		}
		return publishedYear;
	}

	private static int rating(Integer rating) {
		if (rating == null || rating < 1 || rating > 5) {
			throw new InvalidInputException("rating must be from 1 through 5.");
		}
		return rating;
	}

	private static long requiredId(Long id, String field) {
		if (id == null) {
			throw new InvalidInputException(field + " is required.");
		}
		return id;
	}

	private static Collection<Long> asList(Iterable<Long> ids) {
		if (ids instanceof Collection<Long> collection) {
			return collection;
		}
		List<Long> copy = new ArrayList<>();
		ids.forEach(copy::add);
		return copy;
	}
}
