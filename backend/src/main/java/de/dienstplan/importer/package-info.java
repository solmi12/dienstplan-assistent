/**
 * Excel import (M3): the PDL uploads the plan file ("Gesamtplanung", standard layout). {@link
 * de.dienstplan.importer.StandardLayoutReader} reads it into an {@link de.dienstplan.importer.ImportedMonth}
 * (pure, all layout knowledge in one class). POST /api/imports/preview compares it with the home and
 * lists the questions for the PDL (nothing saved); saving with the answers follows.
 * Hours, Soll and Saldo VM are taken as written, never recalculated. Group is never guessed from the title.
 */
package de.dienstplan.importer;
