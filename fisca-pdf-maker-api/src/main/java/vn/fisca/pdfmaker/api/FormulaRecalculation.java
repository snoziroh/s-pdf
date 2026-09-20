package vn.fisca.pdfmaker.api;

/**
 * When spreadsheet formulas are recalculated before a workbook is laid out.
 *
 * <p>A spreadsheet stores both a formula and the value last computed for it.
 * Writing a new value into a cell does not refresh the cached results of the
 * formulas reading it, so a workbook edited programmatically can hold results
 * that no longer follow from its own contents.</p>
 *
 * <p>Excel resolves this with the {@code fullCalcOnLoad} flag: a writer that
 * knows it left stale results behind sets it, and readers recalculate before
 * displaying or printing. {@link #AUTO} follows that flag, which keeps the
 * produced PDF equal to what Excel prints from the same file.</p>
 */
public enum FormulaRecalculation {

    /**
     * Recalculate only what the workbook asks for: every formula when it
     * requests a full recalculation on load, and otherwise the individual
     * cells that carry a formula but no cached result.
     */
    AUTO,

    /**
     * Recalculate every formula, whatever the workbook asks for. Use this
     * when values were written into the workbook by a process that did not
     * request a recalculation.
     */
    ALWAYS,

    /**
     * Never recalculate; render the cached results as they are stored. Cells
     * carrying a formula without a cached result stay empty and raise a
     * warning.
     */
    NEVER
}
