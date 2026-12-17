package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** The id in a mutation does not match a row. Queries return null instead of throwing this. */
public class NotFoundException extends RuntimeException {

	public NotFoundException(String message) {
		super(message);
	}
}
