package mx.nexa;

import androidx.annotation.NonNull;
import androidx.room.*;
import java.util.List;

@Database(entities = {IndexDb.Record.class}, version = 1, exportSchema = false)
public abstract class IndexDb extends RoomDatabase {
    @Entity(tableName = "items", primaryKeys = {"scope","number"})
    public static class Record {
        @NonNull public String scope;
        public long number;
        @NonNull public byte[] payload;

        public Record(@NonNull String scope, long number, @NonNull byte[] payload) {
            this.scope = scope;
            this.number = number;
            this.payload = payload;
        }
    }

    @Dao
    public interface Records {
        @Query("SELECT * FROM items WHERE scope=:scope ORDER BY number DESC")
        List<Record> load(String scope);

        @Query("SELECT * FROM items WHERE scope=:scope AND number<:cursor ORDER BY number DESC LIMIT :count")
        List<Record> page(String scope, long cursor, int count);

        @Insert(onConflict = OnConflictStrategy.REPLACE)
        void write(Record row);

        @Query("DELETE FROM items WHERE scope=:scope AND number=:number")
        void remove(String scope, long number);

        @Query("DELETE FROM items WHERE scope=:scope")
        void clearScope(String scope);
    }
    public abstract Records records();
}
