package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u00000\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0010\u000e\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\r\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B+\u0012\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007¢\u0006\u0002\u0010\bJ\u0019\u0010\u0011\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0003J\u000b\u0010\u0012\u001a\u0004\u0018\u00010\u0007HÆ\u0003J/\u0010\u0013\u001a\u00020\u00002\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00052\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007HÆ\u0001J\u0013\u0010\u0014\u001a\u00020\u00152\b\u0010\u0016\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0017\u001a\u00020\u0018HÖ\u0001J\t\u0010\u0019\u001a\u00020\u0004HÖ\u0001R.\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\n\"\u0004\b\u000b\u0010\fR \u0010\u0006\u001a\u0004\u0018\u00010\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\u000e\"\u0004\b\u000f\u0010\u0010¨\u0006\u001a"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ErrorsBlockList;", "", "details", "Ljava/util/ArrayList;", "", "Lkotlin/collections/ArrayList;", "source", "Lid/mdd/mifare_mdd_lib/model/SourceBlockList;", "(Ljava/util/ArrayList;Lid/mdd/mifare_mdd_lib/model/SourceBlockList;)V", "getDetails", "()Ljava/util/ArrayList;", "setDetails", "(Ljava/util/ArrayList;)V", "getSource", "()Lid/mdd/mifare_mdd_lib/model/SourceBlockList;", "setSource", "(Lid/mdd/mifare_mdd_lib/model/SourceBlockList;)V", "component1", "component2", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ErrorsBlockList {

    @SerializedName("details")
    private ArrayList<String> details;

    @SerializedName("source")
    private SourceBlockList source;

    public ErrorsBlockList() {
        this(null, 0 == true ? 1 : 0, 3, 0 == true ? 1 : 0);
    }

    public static ErrorsBlockList copy$default(ErrorsBlockList errorsBlockList, ArrayList arrayList, SourceBlockList sourceBlockList, int i, Object obj) {
        if ((i & 1) != 0) {
            arrayList = errorsBlockList.details;
        }
        if ((i & 2) != 0) {
            sourceBlockList = errorsBlockList.source;
        }
        return errorsBlockList.copy(arrayList, sourceBlockList);
    }

    public final ArrayList<String> component1() {
        return this.details;
    }

    public final SourceBlockList getSource() {
        return this.source;
    }

    public final ErrorsBlockList copy(ArrayList<String> details, SourceBlockList source) {
        Intrinsics.checkNotNullParameter(details, "details");
        return new ErrorsBlockList(details, source);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ErrorsBlockList)) {
            return false;
        }
        ErrorsBlockList errorsBlockList = (ErrorsBlockList) other;
        return Intrinsics.areEqual(this.details, errorsBlockList.details) && Intrinsics.areEqual(this.source, errorsBlockList.source);
    }

    public int hashCode() {
        int iHashCode = this.details.hashCode() * 31;
        SourceBlockList sourceBlockList = this.source;
        return iHashCode + (sourceBlockList == null ? 0 : sourceBlockList.hashCode());
    }

    public String toString() {
        return "ErrorsBlockList(details=" + this.details + ", source=" + this.source + ')';
    }

    public ErrorsBlockList(ArrayList<String> arrayList, SourceBlockList sourceBlockList) {
        Intrinsics.checkNotNullParameter(arrayList, "details");
        this.details = arrayList;
        this.source = sourceBlockList;
    }

    public ErrorsBlockList(ArrayList arrayList, SourceBlockList sourceBlockList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ArrayList() : arrayList, (i & 2) != 0 ? new SourceBlockList(null, 1, null) : sourceBlockList);
    }

    public final ArrayList<String> getDetails() {
        return this.details;
    }

    public final void setDetails(ArrayList<String> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.details = arrayList;
    }

    public final SourceBlockList getSource() {
        return this.source;
    }

    public final void setSource(SourceBlockList sourceBlockList) {
        this.source = sourceBlockList;
    }
}
