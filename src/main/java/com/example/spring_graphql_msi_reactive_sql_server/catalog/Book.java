package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/**
 * One row of {@code dbo.book}. {@code authorId} is the foreign key. The GraphQL {@code author}
 * and {@code reviews} fields are loaded separately.
 */
public record Book(Long id, String title, String isbn, int publishedYear, Long authorId) {
}
