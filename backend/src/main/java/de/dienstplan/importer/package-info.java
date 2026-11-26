/**
 * Excel import (M3): the PDL uploads the MediFox "Gesamtplanung" export. {@link
 * de.dienstplan.importer.MediFoxPlanReader} reads it into an {@link de.dienstplan.importer.ImportedMonth}
 * (pure, all layout knowledge in one class); saving into the database and the import report follow.
 * Hours, Soll and Saldo VM are taken as written, never recalculated. Group is never guessed from the title.
 */
package de.dienstplan.importer;
