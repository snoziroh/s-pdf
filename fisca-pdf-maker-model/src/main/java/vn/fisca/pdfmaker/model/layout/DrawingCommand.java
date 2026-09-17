package vn.fisca.pdfmaker.model.layout;

/**
 * Fixed-layout drawing operation produced by a layout engine.
 *
 * <p>Commands are executed in list order. That ordering therefore defines
 * painting and stacking order.</p>
 */
public sealed interface DrawingCommand
        permits DrawGlyphRun,
        DrawImage,
        DrawLine,
        DrawRectangle,
        DrawPath {
}