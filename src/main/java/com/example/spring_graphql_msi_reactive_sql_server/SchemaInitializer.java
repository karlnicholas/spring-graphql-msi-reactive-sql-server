package com.example.spring_graphql_msi_reactive_sql_server;

import java.time.Duration;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

/**
 * Creates {@code dbo.author}, {@code dbo.book}, {@code dbo.review}, their indexes, and
 * initial seed rows on startup over R2DBC when they do not already exist.
 *
 * <p>Avoids Flyway/JDBC so no {@code mssql-jdbc} or {@code msal4j} dependency is needed.
 * Set {@code app.schema.init=false} in local tests where no Azure host identity exists.
 */
@Component
@ConditionalOnProperty(name = "app.schema.init", havingValue = "true", matchIfMissing = true)
public class SchemaInitializer implements ApplicationRunner {

	private static final Duration INIT_TIMEOUT = Duration.ofSeconds(90);

	private final DatabaseClient databaseClient;

	public SchemaInitializer(DatabaseClient databaseClient) {
		this.databaseClient = databaseClient;
	}

	@Override
	public void run(ApplicationArguments args) {
		databaseClient.sql("""
				IF OBJECT_ID(N'dbo.author', N'U') IS NULL
				BEGIN
				    CREATE TABLE dbo.author (
				        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_author PRIMARY KEY,
				        first_name NVARCHAR(80) NOT NULL,
				        last_name NVARCHAR(80) NOT NULL
				    );
				END
				""")
			.fetch()
			.rowsUpdated()
			.then(databaseClient.sql("""
				IF OBJECT_ID(N'dbo.book', N'U') IS NULL
				BEGIN
				    CREATE TABLE dbo.book (
				        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_book PRIMARY KEY,
				        title NVARCHAR(200) NOT NULL,
				        isbn NVARCHAR(17) NULL,
				        published_year INT NOT NULL,
				        author_id BIGINT NOT NULL,
				        CONSTRAINT fk_book_author FOREIGN KEY (author_id) REFERENCES dbo.author (id),
				        CONSTRAINT ck_book_published_year CHECK (published_year BETWEEN 1 AND 9999)
				    );
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_book_author_id' AND object_id = OBJECT_ID(N'dbo.book'))
				BEGIN
				    CREATE INDEX ix_book_author_id ON dbo.book (author_id);
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ux_book_isbn' AND object_id = OBJECT_ID(N'dbo.book'))
				BEGIN
				    CREATE UNIQUE INDEX ux_book_isbn ON dbo.book (isbn) WHERE isbn IS NOT NULL;
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF OBJECT_ID(N'dbo.review', N'U') IS NULL
				BEGIN
				    CREATE TABLE dbo.review (
				        id BIGINT IDENTITY (1, 1) NOT NULL CONSTRAINT pk_review PRIMARY KEY,
				        book_id BIGINT NOT NULL,
				        reviewer NVARCHAR(80) NOT NULL,
				        rating INT NOT NULL,
				        comment NVARCHAR(1000) NOT NULL,
				        created_at DATETIME2(0) NOT NULL CONSTRAINT df_review_created_at DEFAULT SYSUTCDATETIME(),
				        CONSTRAINT fk_review_book FOREIGN KEY (book_id) REFERENCES dbo.book (id) ON DELETE CASCADE,
				        CONSTRAINT ck_review_rating CHECK (rating BETWEEN 1 AND 5)
				    );
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = N'ix_review_book_id' AND object_id = OBJECT_ID(N'dbo.review'))
				BEGIN
				    CREATE INDEX ix_review_book_id ON dbo.review (book_id);
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM dbo.author)
				BEGIN
				    SET IDENTITY_INSERT dbo.author ON;
				    INSERT INTO dbo.author (id, first_name, last_name) VALUES
				        (1, N'Ursula', N'Le Guin'),
				        (2, N'Octavia', N'Butler');
				    SET IDENTITY_INSERT dbo.author OFF;
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM dbo.book)
				    AND EXISTS (SELECT 1 FROM dbo.author WHERE id = 1)
				    AND EXISTS (SELECT 1 FROM dbo.author WHERE id = 2)
				BEGIN
				    SET IDENTITY_INSERT dbo.book ON;
				    INSERT INTO dbo.book (id, title, isbn, published_year, author_id) VALUES
				        (1, N'A Wizard of Earthsea', N'9780547773742', 1968, 1),
				        (2, N'The Left Hand of Darkness', N'9780441478125', 1969, 1),
				        (3, N'Kindred', N'9780807083697', 1979, 2);
				    SET IDENTITY_INSERT dbo.book OFF;
				END
				""")
				.fetch()
				.rowsUpdated())
			.then(databaseClient.sql("""
				IF NOT EXISTS (SELECT 1 FROM dbo.review)
				    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 1)
				    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 2)
				    AND EXISTS (SELECT 1 FROM dbo.book WHERE id = 3)
				BEGIN
				    SET IDENTITY_INSERT dbo.review ON;
				    INSERT INTO dbo.review (id, book_id, reviewer, rating, comment, created_at) VALUES
				        (1, 1, N'Avery Chen', 5, N'The opening title in the sample catalog.', '2026-01-15T15:00:00'),
				        (2, 2, N'Avery Chen', 5, N'Second sample review, returned with the book.', '2026-01-15T15:05:00'),
				        (3, 3, N'Jordan Blake', 4, N'Sample review for the second author.', '2026-01-15T15:10:00');
				    SET IDENTITY_INSERT dbo.review OFF;
				END
				""")
				.fetch()
				.rowsUpdated())
			.block(INIT_TIMEOUT);
	}

}
