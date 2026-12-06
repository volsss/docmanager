#!/usr/bin/env python3

import pathlib
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile

import uno
from com.sun.star.beans import PropertyValue


WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"


def make_property(name, value):
    prop = PropertyValue()
    prop.Name = name
    prop.Value = value
    return prop


def hide_grammar_errors(path):
    settings_path = "word/settings.xml"
    grammar_tag = f"{{{WORD_NS}}}hideGrammaticalErrors"
    temporary_path = None

    try:
        with tempfile.NamedTemporaryFile(
            dir=path.parent, suffix=".docx", delete=False
        ) as temporary_file:
            temporary_path = pathlib.Path(temporary_file.name)

        with zipfile.ZipFile(path, "r") as source:
            settings_xml = source.read(settings_path)
            settings = ET.fromstring(settings_xml)
            if settings.tag != f"{{{WORD_NS}}}settings":
                raise RuntimeError(f"Unexpected settings XML in {path}")

            grammar_setting = settings.find(grammar_tag)
            setting_is_enabled = grammar_setting is not None and grammar_setting.get(
                f"{{{WORD_NS}}}val", "true"
            ).lower() not in {"false", "0", "off"}

            if not setting_is_enabled:
                if grammar_setting is None:
                    match = re.search(
                        rb"<(?P<prefix>(?:[A-Za-z_][A-Za-z0-9_.-]*:)?)"
                        rb"doNotTrackMoves\b",
                        settings_xml,
                    )
                    if match is None:
                        match = re.search(
                            rb"<(?P<prefix>(?:[A-Za-z_][A-Za-z0-9_.-]*:)?)"
                            rb"defaultTabStop\b",
                            settings_xml,
                        )
                    if match is None:
                        match = re.search(
                            rb"</(?P<prefix>(?:[A-Za-z_][A-Za-z0-9_.-]*:)?)"
                            rb"settings\s*>",
                            settings_xml,
                        )
                else:
                    match = re.search(
                        rb"<(?P<prefix>(?:[A-Za-z_][A-Za-z0-9_.-]*:)?)"
                        rb"hideGrammaticalErrors\b[^>]*/>",
                        settings_xml,
                    )

                if match is None:
                    raise RuntimeError(f"Could not update grammar settings in {path}")

                setting_xml = (
                    b"<"
                    + match.group("prefix")
                    + b"hideGrammaticalErrors/>"
                )
                if grammar_setting is None:
                    settings_xml = (
                        settings_xml[: match.start()]
                        + setting_xml
                        + settings_xml[match.start() :]
                    )
                else:
                    settings_xml = (
                        settings_xml[: match.start()]
                        + setting_xml
                        + settings_xml[match.end() :]
                    )

                with zipfile.ZipFile(temporary_path, "w") as target:
                    target.comment = source.comment
                    for entry in source.infolist():
                        contents = (
                            settings_xml
                            if entry.filename == settings_path
                            else source.read(entry)
                        )
                        target.writestr(entry, contents)

        if not setting_is_enabled:
            temporary_path.replace(path)
    finally:
        if temporary_path is not None and temporary_path.exists():
            temporary_path.unlink()


def connect_to_office(process, port):
    local_context = uno.getComponentContext()
    resolver = local_context.ServiceManager.createInstanceWithContext(
        "com.sun.star.bridge.UnoUrlResolver", local_context
    )
    connection_url = (
        f"uno:socket,host=127.0.0.1,port={port};urp;StarOffice.ComponentContext"
    )
    deadline = time.monotonic() + 30
    last_error = None

    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("LibreOffice exited before the UNO connection was ready")

        try:
            return resolver.resolve(connection_url)
        except Exception as error:
            last_error = error
            time.sleep(0.25)

    raise RuntimeError(f"Could not connect to LibreOffice: {last_error}")


def update_document(desktop, context, path):
    document = desktop.loadComponentFromURL(
        uno.systemPathToFileUrl(str(path.resolve())),
        "_blank",
        0,
        (
            make_property("Hidden", True),
            make_property("ReadOnly", False),
            make_property("UpdateDocMode", 3),
        ),
    )
    if document is None:
        raise RuntimeError(f"LibreOffice could not open {path}")

    try:
        dispatcher = context.ServiceManager.createInstanceWithContext(
            "com.sun.star.frame.DispatchHelper", context
        )
        dispatcher.executeDispatch(
            document.getCurrentController().getFrame(),
            ".uno:UpdateAll",
            "",
            0,
            (),
        )
        document.store()
        print(f"Updated and saved: {path}")
    finally:
        document.close(True)

    hide_grammar_errors(path)
    print(f"Hidden grammar error indicators: {path}")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Usage: update-docx-fields.py <directory>")

    output_dir = pathlib.Path(sys.argv[1])
    documents = sorted(output_dir.rglob("*.docx"))
    if not documents:
        raise RuntimeError(f"No DOCX files found under {output_dir}")

    with tempfile.TemporaryDirectory(prefix="libreoffice-profile-") as profile_dir:
        port = 2002
        office = subprocess.Popen(
            [
                "soffice",
                "--headless",
                "--nologo",
                "--nodefault",
                "--nofirststartwizard",
                f"-env:UserInstallation={pathlib.Path(profile_dir).as_uri()}",
                f"--accept=socket,host=127.0.0.1,port={port};urp;StarOffice.ServiceManager",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

        try:
            context = connect_to_office(office, port)
            desktop = context.ServiceManager.createInstanceWithContext(
                "com.sun.star.frame.Desktop", context
            )
            for document_path in documents:
                update_document(desktop, context, document_path)
        finally:
            if office.poll() is None:
                office.terminate()
                try:
                    office.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    office.kill()
                    office.wait()


if __name__ == "__main__":
    main()