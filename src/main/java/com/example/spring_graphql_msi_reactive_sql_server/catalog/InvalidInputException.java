package com.example.spring_graphql_msi_reactive_sql_server.catalog;

/** A mutation argument is missing, blank, or outside the column limits. */
public class InvalidInputException extends RuntimeException {

	public InvalidInputException(String message) {
		super(message);
	}
}
