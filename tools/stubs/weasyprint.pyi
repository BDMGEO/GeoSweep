"""Describe the WeasyPrint calls used by the print pack generator."""

class HTML:
    """Represent a document parsed from an in-memory HTML string."""

    def __init__(self, *, string: str) -> None:
        """Parse HTML markup.

        Parameters
        ----------
        string : str
            Complete source document to render.
        """
        ...

    def write_pdf(self, target: str) -> None:
        """Write the rendered pages to a PDF file.

        Parameters
        ----------
        target : str
            Destination filename for the generated document.
        """
        ...
