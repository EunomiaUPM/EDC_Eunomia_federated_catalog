/**
 * Stores of immutable records with optimistic locking: a write names the version it read and loses if another replica
 * wrote first. {@link es.upm.eunomia.catalog.common.store.InMemoryVersionedStore} serves tests and single-node
 * development, {@link es.upm.eunomia.catalog.common.store.SqlVersionedStore} PostgreSQL.
 */
package es.upm.eunomia.catalog.common.store;
