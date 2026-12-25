package com.phonepro.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import static org.junit.jupiter.api.Assertions.*;

class SqliteMigrationRunnerTest {
 @TempDir Path directory;
 SQLiteDataSource database(String name) { var ds=new SQLiteDataSource();ds.setUrl("jdbc:sqlite:"+directory.resolve(name));return ds; }
 @Test void cleanDatabaseInitializesAndRestartsWithoutReseeding() throws Exception {
  var ds=database("clean.db"); var runner=new SqliteMigrationRunner(ds); runner.afterPropertiesSet();
  try(var c=ds.getConnection();var s=c.createStatement()) {
   try(var rs=s.executeQuery("SELECT count(*) FROM schema_migrations")){assertEquals(8,rs.getInt(1));}
   s.execute("UPDATE stores SET name='changed-in-test'");
  }
  runner.afterPropertiesSet();
  try(var c=ds.getConnection();var s=c.createStatement();var rs=s.executeQuery("SELECT name FROM stores LIMIT 1")){assertEquals("changed-in-test",rs.getString(1));}
 }
 @Test void untrackedExistingDatabaseIsNotSeeded() throws Exception {
  var ds=database("existing.db");try(var c=ds.getConnection();var s=c.createStatement()){s.execute("CREATE TABLE existing_data (value TEXT)");s.execute("INSERT INTO existing_data VALUES ('keep')");}
  assertThrows(IllegalStateException.class,()->new SqliteMigrationRunner(ds).afterPropertiesSet());
  try(var c=ds.getConnection();var s=c.createStatement();var rs=s.executeQuery("SELECT value FROM existing_data")){assertEquals("keep",rs.getString(1));}
 }
 @Test void modifiedChecksumOrMissingAppliedMigrationStopsStartup() throws Exception {
  var ds=database("checksum.db");var runner=new SqliteMigrationRunner(ds);runner.afterPropertiesSet();
  try(var c=ds.getConnection();var s=c.createStatement()){s.execute("UPDATE schema_migrations SET checksum='bad' WHERE file_name='V1__schema.sql'");}
  assertThrows(IllegalStateException.class,runner::afterPropertiesSet);
  try(var c=ds.getConnection();var s=c.createStatement()){s.execute("UPDATE schema_migrations SET file_name='V999__removed.sql' WHERE file_name='V1__schema.sql'");}
  assertThrows(IllegalStateException.class,runner::afterPropertiesSet);
 }
 @Test void schemaAndHistoryRollbackTogether() throws Exception {
  var ds=database("atomic.db");var runner=new SqliteMigrationRunner(ds);
  try(var c=ds.getConnection();var s=c.createStatement()) {
   s.execute("CREATE TABLE schema_migrations(file_name TEXT PRIMARY KEY,checksum TEXT NOT NULL,applied_at TEXT NOT NULL)");
   var method=SqliteMigrationRunner.class.getDeclaredMethod("executeScript",Connection.class,String.class,String.class,String.class);method.setAccessible(true);
   var err=assertThrows(InvocationTargetException.class,()->method.invoke(runner,c,"CREATE TABLE temp_test (id INT); INSERT INTO nonexistent_table VALUES (1);","V3__test.sql","checksum"));
   assertInstanceOf(SQLException.class,err.getCause());
   try(var rs=s.executeQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name='temp_test'")){assertEquals(0,rs.getInt(1));}
   try(var rs=s.executeQuery("SELECT count(*) FROM schema_migrations")){assertEquals(0,rs.getInt(1));}
  }
 }
 @Test void migrationNumbersAreNumericalNotLexicographical() throws Exception {
  var runner=new SqliteMigrationRunner(database("unused.db"));var method=SqliteMigrationRunner.class.getDeclaredMethod("version",String.class);method.setAccessible(true);
  var two=(java.math.BigInteger)method.invoke(runner,"V2__seed.sql");var ten=(java.math.BigInteger)method.invoke(runner,"V10__next.sql");
  assertTrue(two.compareTo(ten)<0);
  assertThrows(InvocationTargetException.class,()->method.invoke(runner,"surprise.sql"));
 }
}
