/**
 * Multi-tenancy: which care home (tenant) the current request belongs to, and handing that home
 * to PostgreSQL so row-level security (Flyway V2) filters every query.
 */
package de.dienstplan.tenant;
