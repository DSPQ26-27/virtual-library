package com.biblioteca.importacion.csv;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * Lector CSV mínimo (RFC 4180, como COPY ... FORMAT csv de PostgreSQL): campos separados por comas,
 * entre comillas si contienen comas, comillas ("" dentro) o saltos de línea. Un campo vacío sin comillas
 * es null (igual que COPY); uno vacío entre comillas es la cadena vacía.
 */
public final class LectorCsv {

    private final Reader entrada;
    private int siguiente = -2;
    private long linea = 1;

    public LectorCsv(Reader entrada) {
        this.entrada = entrada;
    }

    /** Línea del fichero en la que empieza el registro que se va a leer (para los mensajes de error). */
    public long linea() {
        return linea;
    }

    /** Siguiente registro, o null al final del fichero. */
    public List<String> registro() throws IOException {
        int c = leer();
        if (c == -1) return null;
        List<String> campos = new ArrayList<>();
        StringBuilder campo = new StringBuilder();
        boolean entreComillas = false;
        boolean conComillas = false;
        while (true) {
            if (entreComillas) {
                if (c == -1) throw new IOException("Comillas sin cerrar en la línea " + linea);
                if (c == '"') {
                    int d = leer();
                    if (d == '"') { campo.append('"'); }
                    else { entreComillas = false; c = d; continue; }
                } else {
                    if (c == '\n') linea++;
                    campo.append((char) c);
                }
            } else if (c == '"' && campo.isEmpty() && !conComillas) {
                entreComillas = true;
                conComillas = true;
            } else if (c == ',') {
                campos.add(valor(campo, conComillas));
                campo.setLength(0);
                conComillas = false;
            } else if (c == '\r' || c == '\n' || c == -1) {
                if (c == '\r') {
                    int d = leer();
                    if (d != '\n') devolver(d);
                }
                if (c != -1) linea++;
                campos.add(valor(campo, conComillas));
                return campos;
            } else {
                campo.append((char) c);
            }
            c = leer();
        }
    }

    private static String valor(StringBuilder campo, boolean conComillas) {
        return campo.isEmpty() && !conComillas ? null : campo.toString();
    }

    private int leer() throws IOException {
        if (siguiente != -2) {
            int c = siguiente;
            siguiente = -2;
            return c;
        }
        return entrada.read();
    }

    private void devolver(int c) {
        siguiente = c;
    }
}
