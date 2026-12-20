package de.dienstplan.importer;

import java.time.YearMonth;
import java.util.List;

import de.dienstplan.importer.PlanPictureReader.LegendCode;

/**
 * What the AI read from the pictures of one plan, kept between the preview and the import ({@link PictureReadings}),
 * so the pictures are read only once. Made by the agents ({@link AgentPlanReader}) or by the one-call reader
 * ({@link PlanPictureReader}).
 */
interface PictureReading {

    /** The plan as the Excel reader would give it; monthIfMissing = the PDL's answer when no month was read. */
    ImportedMonth month(YearMonth monthIfMissing);

    /** The codes the document's legend explains (checked later by {@link LegendCodeCheck}); empty when none. */
    List<LegendCode> legendCodes();
}
