package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** Fields for {@code createBook} and {@code updateBook}. An update replaces every field, including a null isbn. */
public record BookInput(String title, String isbn, Integer publishedYear, Long authorId) {
}
