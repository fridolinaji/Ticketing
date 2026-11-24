package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0007\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B\u0011\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003¢\u0006\u0002\u0010\u0004J\u000b\u0010\b\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u0015\u0010\t\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003HÆ\u0001J\u0013\u0010\n\u001a\u00020\u000b2\b\u0010\f\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\r\u001a\u00020\u000eHÖ\u0001J\t\u0010\u000f\u001a\u00020\u0003HÖ\u0001R \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0005\u0010\u0006\"\u0004\b\u0007\u0010\u0004¨\u0006\u0010"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/SourceTopupAmountList;", "", "parameter", "", "(Ljava/lang/String;)V", "getParameter", "()Ljava/lang/String;", "setParameter", "component1", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class SourceTopupAmountList {

    @SerializedName("parameter")
    private String parameter;

    public SourceTopupAmountList() {
        this(null, 1, 0 == true ? 1 : 0);
    }

    public static SourceTopupAmountList copy$default(SourceTopupAmountList sourceTopupAmountList, String str, int i, Object obj) {
        if ((i & 1) != 0) {
            str = sourceTopupAmountList.parameter;
        }
        return sourceTopupAmountList.copy(str);
    }

    public final String getParameter() {
        return this.parameter;
    }

    public final SourceTopupAmountList copy(String parameter) {
        return new SourceTopupAmountList(parameter);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return (other instanceof SourceTopupAmountList) && Intrinsics.areEqual(this.parameter, ((SourceTopupAmountList) other).parameter);
    }

    public int hashCode() {
        String str = this.parameter;
        if (str == null) {
            return 0;
        }
        return str.hashCode();
    }

    public String toString() {
        return "SourceTopupAmountList(parameter=" + ((Object) this.parameter) + ')';
    }

    public SourceTopupAmountList(String str) {
        this.parameter = str;
    }

    public SourceTopupAmountList(String str, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str);
    }

    public final String getParameter() {
        return this.parameter;
    }

    public final void setParameter(String str) {
        this.parameter = str;
    }
}
