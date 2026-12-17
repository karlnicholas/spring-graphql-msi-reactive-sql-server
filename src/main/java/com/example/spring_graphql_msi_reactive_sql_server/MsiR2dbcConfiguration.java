package com.example.spring_graphql_msi_reactive_sql_server;

import org.mssqllib.r2dbc.mssql.TdsLibOptions;
import org.springframework.boot.r2dbc.autoconfigure.ConnectionFactoryOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Optional Managed Identity customization for user-assigned identities.
 *
 * <p>System-assigned Managed Identity needs no customizer at all because
 * {@code authentication=ActiveDirectoryManagedIdentity} is already on
 * {@code spring.r2dbc.url}. When {@code AZURE_MSI_CLIENT_ID} is set, this bean passes
 * {@link TdsLibOptions#MSI_CLIENT_ID} so the same artifact supports both modes.
 */
@Configuration
public class MsiR2dbcConfiguration {

	@Bean
	ConnectionFactoryOptionsBuilderCustomizer msiOptions(
			Environment environment,
			R2dbcPerformanceMonitor performanceMonitor) {
		String msiClientId = environment.getProperty("AZURE_MSI_CLIENT_ID");
		return builder -> {
			builder.option(TdsLibOptions.AUTHENTICATION, "ActiveDirectoryManagedIdentity");
			if (msiClientId != null && !msiClientId.isBlank()) {
				builder.option(TdsLibOptions.MSI_CLIENT_ID, msiClientId.trim());
			}
			builder.option(TdsLibOptions.PERFORMANCE_LOG_CALLBACK, performanceMonitor);
		};
	}

}
