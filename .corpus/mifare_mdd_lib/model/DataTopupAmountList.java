package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000(\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0010\b\n\u0002\u0018\u0002\n\u0002\b\u0007\n\u0002\u0010\u000b\n\u0002\b\u0003\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B\u001f\u0012\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005¢\u0006\u0002\u0010\u0006J\u0019\u0010\n\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0003J#\u0010\u000b\u001a\u00020\u00002\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0001J\u0013\u0010\f\u001a\u00020\r2\b\u0010\u000e\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u000f\u001a\u00020\u0004HÖ\u0001J\t\u0010\u0010\u001a\u00020\u0011HÖ\u0001R.\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\u0006¨\u0006\u0012"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DataTopupAmountList;", "", "amounts", "Ljava/util/ArrayList;", "", "Lkotlin/collections/ArrayList;", "(Ljava/util/ArrayList;)V", "getAmounts", "()Ljava/util/ArrayList;", "setAmounts", "component1", "copy", "equals", "", "other", "hashCode", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DataTopupAmountList {

    @SerializedName("amounts")
    private ArrayList<Integer> amounts;

    public DataTopupAmountList() {
        this(null, 1, 0 == true ? 1 : 0);
    }

    public static DataTopupAmountList copy$default(DataTopupAmountList dataTopupAmountList, ArrayList arrayList, int i, Object obj) {
        if ((i & 1) != 0) {
            arrayList = dataTopupAmountList.amounts;
        }
        return dataTopupAmountList.copy(arrayList);
    }

    public final ArrayList<Integer> component1() {
        return this.amounts;
    }

    public final DataTopupAmountList copy(ArrayList<Integer> amounts) {
        Intrinsics.checkNotNullParameter(amounts, "amounts");
        return new DataTopupAmountList(amounts);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return (other instanceof DataTopupAmountList) && Intrinsics.areEqual(this.amounts, ((DataTopupAmountList) other).amounts);
    }

    public int hashCode() {
        return this.amounts.hashCode();
    }

    public String toString() {
        return "DataTopupAmountList(amounts=" + this.amounts + ')';
    }

    public DataTopupAmountList(ArrayList<Integer> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "amounts");
        this.amounts = arrayList;
    }

    public DataTopupAmountList(ArrayList arrayList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ArrayList() : arrayList);
    }

    public final ArrayList<Integer> getAmounts() {
        return this.amounts;
    }

    public final void setAmounts(ArrayList<Integer> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.amounts = arrayList;
    }
}
