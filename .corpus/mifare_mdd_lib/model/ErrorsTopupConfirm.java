package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u00000\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\u0010\u000e\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\b\r\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B+\u0012\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007¢\u0006\u0002\u0010\bJ\u0019\u0010\u0011\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u0005HÆ\u0003J\u000b\u0010\u0012\u001a\u0004\u0018\u00010\u0007HÆ\u0003J/\u0010\u0013\u001a\u00020\u00002\u0018\b\u0002\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00052\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0007HÆ\u0001J\u0013\u0010\u0014\u001a\u00020\u00152\b\u0010\u0016\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0017\u001a\u00020\u0018HÖ\u0001J\t\u0010\u0019\u001a\u00020\u0004HÖ\u0001R.\u0010\u0002\u001a\u0012\u0012\u0004\u0012\u00020\u00040\u0003j\b\u0012\u0004\u0012\u00020\u0004`\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\n\"\u0004\b\u000b\u0010\fR \u0010\u0006\u001a\u0004\u0018\u00010\u00078\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\u000e\"\u0004\b\u000f\u0010\u0010¨\u0006\u001a"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ErrorsTopupConfirm;", "", "details", "Ljava/util/ArrayList;", "", "Lkotlin/collections/ArrayList;", "source", "Lid/mdd/mifare_mdd_lib/model/SourceTopupConfirm;", "(Ljava/util/ArrayList;Lid/mdd/mifare_mdd_lib/model/SourceTopupConfirm;)V", "getDetails", "()Ljava/util/ArrayList;", "setDetails", "(Ljava/util/ArrayList;)V", "getSource", "()Lid/mdd/mifare_mdd_lib/model/SourceTopupConfirm;", "setSource", "(Lid/mdd/mifare_mdd_lib/model/SourceTopupConfirm;)V", "component1", "component2", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ErrorsTopupConfirm {

    @SerializedName("details")
    private ArrayList<String> details;

    @SerializedName("source")
    private SourceTopupConfirm source;

    public ErrorsTopupConfirm() {
        this(null, 0 == true ? 1 : 0, 3, 0 == true ? 1 : 0);
    }

    public static ErrorsTopupConfirm copy$default(ErrorsTopupConfirm errorsTopupConfirm, ArrayList arrayList, SourceTopupConfirm sourceTopupConfirm, int i, Object obj) {
        if ((i & 1) != 0) {
            arrayList = errorsTopupConfirm.details;
        }
        if ((i & 2) != 0) {
            sourceTopupConfirm = errorsTopupConfirm.source;
        }
        return errorsTopupConfirm.copy(arrayList, sourceTopupConfirm);
    }

    public final ArrayList<String> component1() {
        return this.details;
    }

    public final SourceTopupConfirm getSource() {
        return this.source;
    }

    public final ErrorsTopupConfirm copy(ArrayList<String> details, SourceTopupConfirm source) {
        Intrinsics.checkNotNullParameter(details, "details");
        return new ErrorsTopupConfirm(details, source);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ErrorsTopupConfirm)) {
            return false;
        }
        ErrorsTopupConfirm errorsTopupConfirm = (ErrorsTopupConfirm) other;
        return Intrinsics.areEqual(this.details, errorsTopupConfirm.details) && Intrinsics.areEqual(this.source, errorsTopupConfirm.source);
    }

    public int hashCode() {
        int iHashCode = this.details.hashCode() * 31;
        SourceTopupConfirm sourceTopupConfirm = this.source;
        return iHashCode + (sourceTopupConfirm == null ? 0 : sourceTopupConfirm.hashCode());
    }

    public String toString() {
        return "ErrorsTopupConfirm(details=" + this.details + ", source=" + this.source + ')';
    }

    public ErrorsTopupConfirm(ArrayList<String> arrayList, SourceTopupConfirm sourceTopupConfirm) {
        Intrinsics.checkNotNullParameter(arrayList, "details");
        this.details = arrayList;
        this.source = sourceTopupConfirm;
    }

    public ErrorsTopupConfirm(ArrayList arrayList, SourceTopupConfirm sourceTopupConfirm, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ArrayList() : arrayList, (i & 2) != 0 ? new SourceTopupConfirm(null, 1, null) : sourceTopupConfirm);
    }

    public final ArrayList<String> getDetails() {
        return this.details;
    }

    public final void setDetails(ArrayList<String> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.details = arrayList;
    }

    public final SourceTopupConfirm getSource() {
        return this.source;
    }

    public final void setSource(SourceTopupConfirm sourceTopupConfirm) {
        this.source = sourceTopupConfirm;
    }
}
