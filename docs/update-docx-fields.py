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


def serialize_xml_preserving_namespaces(root, original_xml):
    serialized = ET.tostring(root, encoding="utf-8", xml_declaration=True)

    def root_tag_bounds(xml):
        start = 0
        while True:
            start = xml.find(b"<", start)
            if start == -1:
                raise RuntimeError("XML document has no root element")
            if xml[start + 1 : start + 2] not in {b"?", b"!"}:
                break
            start += 1

        quote = None
        for end in range(start + 1, len(xml)):
            char = xml[end : end + 1]
            if quote is not None:
                if char == quote:
                    quote = None
            elif char in {b"'", b'"'}:
                quote = char
            elif char == b">":
                return start, end + 1

        raise RuntimeError("XML root element is not closed")

    def namespace_declarations(root_tag):
        return {
            prefix or b"": uri
            for prefix, _, uri in re.findall(
                rb"\s+xmlns(?::([A-Za-z_][A-Za-z0-9_.-]*))?\s*=\s*([\"'])(.*?)\2",
                root_tag,
            )
        }

    original_start, original_end = root_tag_bounds(original_xml)
    serialized_start, serialized_end = root_tag_bounds(serialized)
    original_root = original_xml[original_start:original_end]
    serialized_root = serialized[serialized_start:serialized_end]
    original_namespaces = namespace_declarations(original_root)
    serialized_namespaces = namespace_declarations(serialized_root)
    missing = b"".join(
        b" xmlns"
        + (b":" + prefix if prefix else b"")
        + b'="'
        + uri
        + b'"'
        for prefix, uri in original_namespaces.items()
        if prefix not in serialized_namespaces
    )

    if not missing:
        return serialized

    updated_root = serialized_root[:-1] + missing + b">"
    return serialized[:serialized_start] + updated_root + serialized[serialized_end:]


def make_property(name, value):
    prop = PropertyValue()
    prop.Name = name
    prop.Value = value
    return prop


def suppress_proofing(path):
    run_tag = f"{{{WORD_NS}}}r"
    run_properties_tag = f"{{{WORD_NS}}}rPr"
    no_proof_tag = f"{{{WORD_NS}}}noProof"
    proof_error_tag = f"{{{WORD_NS}}}proofErr"
    value_tag = f"{{{WORD_NS}}}val"
    run_property_order = [
        "rStyle",
        "rFonts",
        "b",
        "bCs",
        "i",
        "iCs",
        "caps",
        "smallCaps",
        "strike",
        "dstrike",
        "outline",
        "shadow",
        "emboss",
        "imprint",
        "noProof",
        "snapToGrid",
        "vanish",
        "webHidden",
        "color",
        "spacing",
        "w",
        "kern",
        "position",
        "sz",
        "szCs",
        "highlight",
        "u",
        "effect",
        "bdr",
        "shd",
        "fitText",
        "vertAlign",
        "rtl",
        "cs",
        "em",
        "lang",
        "eastAsianLayout",
        "specVanish",
        "oMath",
        "rPrChange",
    ]
    property_order = {name: index for index, name in enumerate(run_property_order)}
    no_proof_order = property_order["noProof"]
    temporary_path = None
    changed = False

    try:
        with tempfile.NamedTemporaryFile(
            dir=path.parent, suffix=".docx", delete=False
        ) as temporary_file:
            temporary_path = pathlib.Path(temporary_file.name)

        with zipfile.ZipFile(path, "r") as source:
            with zipfile.ZipFile(temporary_path, "w") as target:
                target.comment = source.comment
                for entry in source.infolist():
                    contents = source.read(entry)
                    if entry.filename.startswith("word/") and entry.filename.endswith(
                        ".xml"
                    ):
                        for prefix, namespace in re.findall(
                            rb"xmlns(?::([A-Za-z_][A-Za-z0-9_.-]*))?=['\"]([^'\"]+)['\"]",
                            contents,
                        ):
                            if prefix == b"xml" or re.fullmatch(rb"ns\d+", prefix):
                                continue
                            ET.register_namespace(
                                prefix.decode("ascii"), namespace.decode("utf-8")
                            )

                        parser = ET.XMLParser(
                            target=ET.TreeBuilder(insert_comments=True, insert_pis=True)
                        )
                        root = ET.fromstring(contents, parser=parser)
                        part_changed = False
                        for parent in root.iter():
                            for child in list(parent):
                                if child.tag == proof_error_tag:
                                    parent.remove(child)
                                    part_changed = True

                        for run in root.iter(run_tag):
                            run_properties = run.find(run_properties_tag)
                            if run_properties is None:
                                run_properties = ET.Element(run_properties_tag)
                                run.insert(0, run_properties)

                            no_proof = run_properties.find(no_proof_tag)
                            if no_proof is not None:
                                value = no_proof.get(value_tag)
                                if value is not None and value.lower() in {
                                    "false",
                                    "0",
                                    "off",
                                }:
                                    no_proof.set(value_tag, "1")
                                    part_changed = True
                                continue

                            no_proof = ET.Element(no_proof_tag)
                            insert_at = len(run_properties)
                            for index, prop in enumerate(run_properties):
                                prop_name = prop.tag.rsplit("}", 1)[-1]
                                if property_order.get(prop_name, -1) > no_proof_order:
                                    insert_at = index
                                    break
                            run_properties.insert(insert_at, no_proof)
                            part_changed = True

                        if part_changed:
                            contents = serialize_xml_preserving_namespaces(
                                root, contents
                            )
                            changed = True

                    target.writestr(entry, contents)

        if changed:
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

    suppress_proofing(path)
    print(f"Skipped spelling and grammar checks: {path}")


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