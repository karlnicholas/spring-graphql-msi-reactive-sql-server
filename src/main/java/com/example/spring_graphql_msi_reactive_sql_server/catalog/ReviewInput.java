package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** Fields for {@code createReview}. */
public record ReviewInput(Long bookId, String reviewer, Integer rating, String comment) {
}
