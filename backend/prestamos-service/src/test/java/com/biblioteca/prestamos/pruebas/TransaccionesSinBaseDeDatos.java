package com.biblioteca.prestamos.pruebas;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Gestor de transacciones vacío para las pruebas unitarias de servicios con TransactionTemplate. */
public class TransaccionesSinBaseDeDatos extends AbstractPlatformTransactionManager {

    private int confirmadas;
    private int revertidas;

    public int confirmadas() { return confirmadas; }
    public int revertidas() { return revertidas; }

    @Override
    protected Object doGetTransaction() {
        return new Object();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        // Sin recursos: solo se cuentan confirmaciones y reversiones.
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        confirmadas++;
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        revertidas++;
    }
}
