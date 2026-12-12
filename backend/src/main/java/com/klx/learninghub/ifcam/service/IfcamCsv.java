package com.klx.learninghub.ifcam.service;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** Formatos de saída do FD (3.5): UTF-8 com BOM, aspas padrão, linhas CRLF; o diretório usa ';' e o relatório ','. */
public final class IfcamCsv {

    private static final String BOM = "﻿";

    private IfcamCsv() {
    }

    /** Diretório: 28 colunas, delimitador ';', datas dd/MM/yyyy (já vêm formatadas). */
    public static byte[] directory(List<String> columns, List<List<String>> rows) {
        return write(';', columns, rows);
    }

    /** Relatório de alterações: ExternalId, Action, Field, Before, After, delimitador ','. */
    public static byte[] changeReport(List<List<String>> rows) {
        return write(',', List.of("ExternalId", "Action", "Field", "Before", "After"), rows);
    }

    private static byte[] write(char delimiter, List<String> header, List<List<String>> rows) {
        try (StringWriter out = new StringWriter(); CSVPrinter p = new CSVPrinter(out,
                CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setRecordSeparator("\r\n").build())) {
            p.printRecord(header);
            for (List<String> r : rows) {
                p.printRecord(r);
            }
            p.flush();
            return (BOM + out).getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
