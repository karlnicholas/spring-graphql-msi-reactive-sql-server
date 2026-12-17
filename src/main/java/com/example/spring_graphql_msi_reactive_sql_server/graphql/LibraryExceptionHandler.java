package com.example.spring_graphql_msi_reactive_sql_server.graphql;

import com.example.spring_graphql_msi_reactive_sql_server.catalog.ConflictException;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.InvalidInputException;
import com.example.spring_graphql_msi_reactive_sql_server.catalog.NotFoundException;

import graphql.GraphQLError;
import io.r2dbc.spi.R2dbcDataIntegrityViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.web.bind.annotation.ControllerAdvice;

/**
 * Turns catalog failures into GraphQL errors. The message is the one the client sees.
 * Database exceptions keep their detail in the log and send a short message here.
 */
@ControllerAdvice
public class LibraryExceptionHandler {

	private static final String REJECTED = "The database rejected that change. Check ids, the ISBN, and the field limits.";

	@GraphQlExceptionHandler
	public GraphQLError notFound(NotFoundException exception) {
		return error(ErrorType.NOT_FOUND, exception.getMessage());
	}

	@GraphQlExceptionHandler
	public GraphQLError conflict(ConflictException exception) {
		return error(ErrorType.BAD_REQUEST, exception.getMessage());
	}

	@GraphQlExceptionHandler
	public GraphQLError invalid(InvalidInputException exception) {
		return error(ErrorType.BAD_REQUEST, exception.getMessage());
	}

	@GraphQlExceptionHandler
	public GraphQLError integrity(DataIntegrityViolationException exception) {
		return error(ErrorType.BAD_REQUEST, REJECTED);
	}

	@GraphQlExceptionHandler
	public GraphQLError integrity(R2dbcDataIntegrityViolationException exception) {
		return error(ErrorType.BAD_REQUEST, REJECTED);
	}

	private static GraphQLError error(ErrorType type, String message) {
		return GraphQLError.newError().errorType(type).message(message).build();
	}
}
