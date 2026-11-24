package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000*\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0010\u000e\n\u0002\u0018\u0002\n\u0002\b\u0007\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B\u001f\u0012\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005¢\u0006\u0002\u0010\u0006J\u0019\u0010\n\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0003J#\u0010\u000b\u001a\u00020\u00002\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0001J\u0013\u0010\f\u001a\u00020\r2\b\u0010\u000e\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u000f\u001a\u00020\u0010HÖ\u0001J\t\u0010\u0011\u001a\u00020\u0004HÖ\u0001R.\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\u0006¨\u0006\u0012"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DataBlockList;", "", "blockList", "Ljava/util/ArrayList;", "", "Lkotlin/collections/ArrayList;", "(Ljava/util/ArrayList;)V", "getBlockList", "()Ljava/util/ArrayList;", "setBlockList", "component1", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DataBlockList {

    @SerializedName("block_list")
    private ArrayList<String> blockList;

    public DataBlockList() {
        this(null, 1, 0 == true ? 1 : 0);
    }

    public static DataBlockList copy$default(DataBlockList dataBlockList, ArrayList arrayList, int i, Object obj) {
        if ((i & 1) != 0) {
            arrayList = dataBlockList.blockList;
        }
        return dataBlockList.copy(arrayList);
    }

    public final ArrayList<String> component1() {
        return this.blockList;
    }

    public final DataBlockList copy(ArrayList<String> blockList) {
        Intrinsics.checkNotNullParameter(blockList, "blockList");
        return new DataBlockList(blockList);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return (other instanceof DataBlockList) && Intrinsics.areEqual(this.blockList, ((DataBlockList) other).blockList);
    }

    public int hashCode() {
        return this.blockList.hashCode();
    }

    public String toString() {
        return "DataBlockList(blockList=" + this.blockList + ')';
    }

    public DataBlockList(ArrayList<String> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "blockList");
        this.blockList = arrayList;
    }

    public DataBlockList(ArrayList arrayList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ArrayList() : arrayList);
    }

    public final ArrayList<String> getBlockList() {
        return this.blockList;
    }

    public final void setBlockList(ArrayList<String> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.blockList = arrayList;
    }
}
