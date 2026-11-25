/**
 * Employees of a home, managed by the PDL (later also read from the MediFox export, M3).
 * Title is free text for display; the group (FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE) is what the
 * rules use. Contracts have a free name and hours as written (per week or per year); a change gets a new
 * contract row from a date, the old one ends the day before.
 */
package de.dienstplan.employees;
