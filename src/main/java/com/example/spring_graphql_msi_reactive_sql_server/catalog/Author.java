package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/**
 * One row of {@code dbo.author}. {@code books} is loaded by a GraphQL batch mapper, not stored here.
 */
public record Author(Long id, String firstName, String lastName) {
}
