package com.example.spring_graphql_msi_reactive_sql_server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Reactive GraphQL library catalog on Azure SQL Database using Azure Managed Identity (MSI).
 *
 * <p>All SQL traffic uses {@code org.mssqllib.r2dbc.mssql} with built-in Managed Identity
 * support (App Service / Container Apps {@code IDENTITY_ENDPOINT} or IMDS), with no MSAL,
 * Azure Identity SDK, Flyway, or JDBC dependency.
 */
@SpringBootApplication
public class SpringGraphqlMsiReactiveSqlServerApplication {

	public static void main(String[] args) {
		SpringApplication.run(SpringGraphqlMsiReactiveSqlServerApplication.class, args);
	}

}
