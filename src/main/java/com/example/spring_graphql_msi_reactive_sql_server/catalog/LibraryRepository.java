package com.example.spring_graphql_msi_reactive_sql_server.catalog;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Objects;

import io.r2dbc.spi.Readable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * SQL for the catalog. Inserts use {@code OUTPUT INSERTED} because this R2DBC driver
 * throws from {@code Statement.returnGeneratedValues}. Spring Data {@code save()} on a
 * new row calls that method, so this demo uses {@link DatabaseClient} instead.
 * <p>
 * {@code :name} markers are Spring's. The connection metadata name is
 * {@code Microsoft SQL Server}, so Spring rewrites them to the driver's {@code @} markers.
 */
@Repository
public class LibraryRepository {

	private static final DateTimeFormatter CREATED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

	private final DatabaseClient databaseClient;

	public LibraryRepository(DatabaseClient databaseClient) {
		this.databaseClient = databaseClient;
	}

	public Flux<Author> findAuthors() {
		return databaseClient.sql("""
				SELECT id, first_name, last_name
				FROM dbo.author
				ORDER BY last_name, first_name, id
				""")
				.map((row, metadata) -> mapAuthor(row))
				.all();
	}

	public Mono<Author> findAuthor(long id) {
		return databaseClient.sql("""
				SELECT id, first_name, last_name
				FROM dbo.author
				WHERE id = :id
				""")
				.bind("id", id)
				.map((row, metadata) -> mapAuthor(row))
				.all()
				.next();
	}

	public Flux<Author> findAuthorsByIds(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return Flux.empty();
		}
		return databaseClient.sql("""
				SELECT id, first_name, last_name
				FROM dbo.author
				WHERE id IN (:ids)
				""")
				.bind("ids", ids)
				.map((row, metadata) -> mapAuthor(row))
				.all();
	}

	public Mono<Author> insertAuthor(String firstName, String lastName) {
		return databaseClient.sql("""
				INSERT INTO dbo.author (first_name, last_name)
				OUTPUT INSERTED.id, INSERTED.first_name, INSERTED.last_name
				VALUES (:firstName, :lastName)
				""")
				.bind("firstName", firstName)
				.bind("lastName", lastName)
				.map((row, metadata) -> mapAuthor(row))
				.one();
	}

	public Mono<Author> updateAuthor(long id, String firstName, String lastName) {
		return databaseClient.sql("""
				UPDATE dbo.author
				SET first_name = :firstName, last_name = :lastName
				OUTPUT INSERTED.id, INSERTED.first_name, INSERTED.last_name
				WHERE id = :id
				""")
				.bind("id", id)
				.bind("firstName", firstName)
				.bind("lastName", lastName)
				.map((row, metadata) -> mapAuthor(row))
				.all()
				.next();
	}

	public Mono<Long> deleteAuthor(long id) {
		return databaseClient.sql("DELETE FROM dbo.author WHERE id = :id")
				.bind("id", id)
				.fetch()
				.rowsUpdated();
	}

	public Mono<Integer> countBooksByAuthor(long authorId) {
		return databaseClient.sql("""
				SELECT COUNT(*) AS book_count
				FROM dbo.book
				WHERE author_id = :authorId
				""")
				.bind("authorId", authorId)
				.map((row, metadata) -> Objects.requireNonNull(row.get("book_count", Integer.class)))
				.one();
	}

	public Flux<Book> findBooks(Long authorId, String titleContains) {
		StringBuilder sql = new StringBuilder("""
				SELECT id, title, isbn, published_year, author_id
				FROM dbo.book
				""");
		boolean hasAuthor = authorId != null;
		boolean hasTitle = titleContains != null;
		if (hasAuthor || hasTitle) {
			sql.append(" WHERE ");
			if (hasAuthor) {
				sql.append("author_id = :authorId");
			}
			if (hasAuthor && hasTitle) {
				sql.append(" AND ");
			}
			if (hasTitle) {
				sql.append("UPPER(title) LIKE UPPER(:titleContains) ESCAPE '!'");
			}
		}
		sql.append(" ORDER BY title, id");
		DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql.toString());
		if (hasAuthor) {
			spec = spec.bind("authorId", authorId);
		}
		if (hasTitle) {
			spec = spec.bind("titleContains", likeContains(titleContains));
		}
		return spec.map((row, metadata) -> mapBook(row)).all();
	}

	public Mono<Book> findBook(long id) {
		return databaseClient.sql("""
				SELECT id, title, isbn, published_year, author_id
				FROM dbo.book
				WHERE id = :id
				""")
				.bind("id", id)
				.map((row, metadata) -> mapBook(row))
				.all()
				.next();
	}

	public Flux<Book> findBooksByIds(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return Flux.empty();
		}
		return databaseClient.sql("""
				SELECT id, title, isbn, published_year, author_id
				FROM dbo.book
				WHERE id IN (:ids)
				""")
				.bind("ids", ids)
				.map((row, metadata) -> mapBook(row))
				.all();
	}

	public Flux<Book> findBooksByAuthorIds(Collection<Long> authorIds) {
		if (authorIds.isEmpty()) {
			return Flux.empty();
		}
		return databaseClient.sql("""
				SELECT id, title, isbn, published_year, author_id
				FROM dbo.book
				WHERE author_id IN (:authorIds)
				ORDER BY title, id
				""")
				.bind("authorIds", authorIds)
				.map((row, metadata) -> mapBook(row))
				.all();
	}

	public Mono<Book> insertBook(String title, String isbn, int publishedYear, long authorId) {
		return bindIsbn(databaseClient.sql("""
				INSERT INTO dbo.book (title, isbn, published_year, author_id)
				OUTPUT INSERTED.id, INSERTED.title, INSERTED.isbn,
				       INSERTED.published_year, INSERTED.author_id
				VALUES (:title, :isbn, :publishedYear, :authorId)
				""")
				.bind("title", title)
				.bind("publishedYear", publishedYear)
				.bind("authorId", authorId), isbn)
				.map((row, metadata) -> mapBook(row))
				.one();
	}

	public Mono<Book> updateBook(long id, String title, String isbn, int publishedYear, long authorId) {
		return bindIsbn(databaseClient.sql("""
				UPDATE dbo.book
				SET title = :title, isbn = :isbn, published_year = :publishedYear, author_id = :authorId
				OUTPUT INSERTED.id, INSERTED.title, INSERTED.isbn,
				       INSERTED.published_year, INSERTED.author_id
				WHERE id = :id
				""")
				.bind("id", id)
				.bind("title", title)
				.bind("publishedYear", publishedYear)
				.bind("authorId", authorId), isbn)
				.map((row, metadata) -> mapBook(row))
				.all()
				.next();
	}

	public Mono<Long> deleteBook(long id) {
		return databaseClient.sql("DELETE FROM dbo.book WHERE id = :id")
				.bind("id", id)
				.fetch()
				.rowsUpdated();
	}

	public Flux<Review> findReviewsByBookIds(Collection<Long> bookIds) {
		if (bookIds.isEmpty()) {
			return Flux.empty();
		}
		return databaseClient.sql("""
				SELECT id, book_id, reviewer, rating, comment, created_at
				FROM dbo.review
				WHERE book_id IN (:bookIds)
				ORDER BY created_at, id
				""")
				.bind("bookIds", bookIds)
				.map((row, metadata) -> mapReview(row))
				.all();
	}

	public Mono<Review> insertReview(long bookId, String reviewer, int rating, String comment) {
		return databaseClient.sql("""
				INSERT INTO dbo.review (book_id, reviewer, rating, comment)
				OUTPUT INSERTED.id, INSERTED.book_id, INSERTED.reviewer,
				       INSERTED.rating, INSERTED.comment, INSERTED.created_at
				VALUES (:bookId, :reviewer, :rating, :comment)
				""")
				.bind("bookId", bookId)
				.bind("reviewer", reviewer)
				.bind("rating", rating)
				.bind("comment", comment)
				.map((row, metadata) -> mapReview(row))
				.one();
	}

	public Mono<Long> deleteReview(long id) {
		return databaseClient.sql("DELETE FROM dbo.review WHERE id = :id")
				.bind("id", id)
				.fetch()
				.rowsUpdated();
	}

	private static DatabaseClient.GenericExecuteSpec bindIsbn(DatabaseClient.GenericExecuteSpec spec, String isbn) {
		if (isbn == null) {
			return spec.bindNull("isbn", String.class);
		}
		return spec.bind("isbn", isbn);
	}

	/**
	 * Wraps a user substring for {@code LIKE ... ESCAPE '!'}. {@code %}, {@code _}, and {@code [}
	 * in the input stay literal characters.
	 */
	private static String likeContains(String value) {
		String escaped = value
				.replace("!", "!!")
				.replace("%", "!%")
				.replace("_", "!_")
				.replace("[", "![");
		return "%" + escaped + "%";
	}

	private static Author mapAuthor(Readable row) {
		return new Author(longValue(row, "id"), text(row, "first_name"), text(row, "last_name"));
	}

	private static Book mapBook(Readable row) {
		return new Book(
				longValue(row, "id"),
				text(row, "title"),
				row.get("isbn", String.class),
				Objects.requireNonNull(row.get("published_year", Integer.class)),
				longValue(row, "author_id"));
	}

	private static Review mapReview(Readable row) {
		LocalDateTime createdAt = Objects.requireNonNull(row.get("created_at", LocalDateTime.class));
		return new Review(
				longValue(row, "id"),
				longValue(row, "book_id"),
				text(row, "reviewer"),
				Objects.requireNonNull(row.get("rating", Integer.class)),
				text(row, "comment"),
				CREATED_AT.format(createdAt));
	}

	private static long longValue(Readable row, String name) {
		return Objects.requireNonNull(row.get(name, Long.class), name);
	}

	private static String text(Readable row, String name) {
		return Objects.requireNonNull(row.get(name, String.class), name);
	}
}
