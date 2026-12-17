package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** Fields for {@code createAuthor} and {@code updateAuthor}. An update replaces both names. */
public record AuthorInput(String firstName, String lastName) {
}
