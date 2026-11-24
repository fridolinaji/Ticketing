package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u00000\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0010\u000e\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\r\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B+\u0012\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007¢\u0006\u0002\u0010\bJ\u0019\u0010\u0011\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0003J\u000b\u0010\u0012\u001a\u0004\u0018\u00010\u0007HÆ\u0003J/\u0010\u0013\u001a\u00020\u00002\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00052\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007HÆ\u0001J\u0013\u0010\u0014\u001a\u00020\u00152\b\u0010\u0016\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0017\u001a\u00020\u0018HÖ\u0001J\t\u0010\u0019\u001a\u00020\u0004HÖ\u0001R.\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\n\"\u0004\b\u000b\u0010\fR \u0010\u0006\u001a\u0004\u0018\u00010\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\u000e\"\u0004\b\u000f\u0010\u0010¨\u0006\u001a"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ErrorsTopupAmountList;", "", "details", "Ljava/util/ArrayList;", "", "Lkotlin/collections/ArrayList;", "source", "Lid/mdd/mifare_mdd_lib/model/SourceTopupAmountList;", "(Ljava/util/ArrayList;Lid/mdd/mifare_mdd_lib/model/SourceTopupAmountList;)V", "getDetails", "()Ljava/util/ArrayList;", "setDetails", "(Ljava/util/ArrayList;)V", "getSource", "()Lid/mdd/mifare_mdd_lib/model/SourceTopupAmountList;", "setSource", "(Lid/mdd/mifare_mdd_lib/model/SourceTopupAmountList;)V", "component1", "component2", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ErrorsTopupAmountList {

    @SerializedName("details")
    private ArrayList<String> details;

    @SerializedName("source")
    private SourceTopupAmountList source;

    public ErrorsTopupAmountList() {
        this(null, 0 == true ? 1 : 0, 3, 0 == true ? 1 : 0);
    }

    public static ErrorsTopupAmountList copy$default(ErrorsTopupAmountList errorsTopupAmountList, ArrayList arrayList, SourceTopupAmountList sourceTopupAmountList, int i, Object obj) {
        if ((i & 1) != 0) {
            arrayList = errorsTopupAmountList.details;
        }
        if ((i & 2) != 0) {
            sourceTopupAmountList = errorsTopupAmountList.source;
        }
        return errorsTopupAmountList.copy(arrayList, sourceTopupAmountList);
    }

    public final ArrayList<String> component1() {
        return this.details;
    }

    public final SourceTopupAmountList getSource() {
        return this.source;
    }

    public final ErrorsTopupAmountList copy(ArrayList<String> details, SourceTopupAmountList source) {
        Intrinsics.checkNotNullParameter(details, "details");
        return new ErrorsTopupAmountList(details, source);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ErrorsTopupAmountList)) {
            return false;
        }
        ErrorsTopupAmountList errorsTopupAmountList = (ErrorsTopupAmountList) other;
        return Intrinsics.areEqual(this.details, errorsTopupAmountList.details) && Intrinsics.areEqual(this.source, errorsTopupAmountList.source);
    }

    public int hashCode() {
        int iHashCode = this.details.hashCode() * 31;
        SourceTopupAmountList sourceTopupAmountList = this.source;
        return iHashCode + (sourceTopupAmountList == null ? 0 : sourceTopupAmountList.hashCode());
    }

    public String toString() {
        return "ErrorsTopupAmountList(details=" + this.details + ", source=" + this.source + ')';
    }

    public ErrorsTopupAmountList(ArrayList<String> arrayList, SourceTopupAmountList sourceTopupAmountList) {
        Intrinsics.checkNotNullParameter(arrayList, "details");
        this.details = arrayList;
        this.source = sourceTopupAmountList;
    }

    public ErrorsTopupAmountList(ArrayList arrayList, SourceTopupAmountList sourceTopupAmountList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ArrayList() : arrayList, (i & 2) != 0 ? new SourceTopupAmountList(null, 1, null) : sourceTopupAmountList);
    }

    public final ArrayList<String> getDetails() {
        return this.details;
    }

    public final void setDetails(ArrayList<String> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.details = arrayList;
    }

    public final SourceTopupAmountList getSource() {
        return this.source;
    }

    public final void setSource(SourceTopupAmountList sourceTopupAmountList) {
        this.source = sourceTopupAmountList;
    }
}
