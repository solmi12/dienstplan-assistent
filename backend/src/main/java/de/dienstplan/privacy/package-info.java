/**
 * Data protection requests of employees (GDPR Art. 15-17): everything the app stores about one person, as one
 * file for the PDL to hand over. Reads the other modules' tables with plain SQL (row-level security applies);
 * changes nothing except one audit row.
 */
package de.dienstplan.privacy;
