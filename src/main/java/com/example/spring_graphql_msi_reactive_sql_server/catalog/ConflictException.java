package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** The mutation is well formed, and the current rows do not allow it. */
public class ConflictException extends RuntimeException {

	public ConflictException(String message) {
		super(message);
	}
}
