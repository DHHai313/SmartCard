package com.hospital.station;

import com.hospital.contract.StationApi.Challenge;
import com.hospital.contract.StationApi.Claim;
import com.hospital.contract.StationApi.Command;
import com.hospital.contract.StationApi.CompleteRequest;
import com.hospital.contract.StationApi.CompleteResult;
import com.hospital.contract.StationApi.PinReply;
import com.hospital.contract.StationApi.PinRequest;
import com.hospital.contract.StationApi.Proof;
import com.hospital.contract.StationApi.SyncRequest;

public interface ServerApi {
    /** null nếu quầy không có lệnh nào. */
    Command next();

    Challenge challenge();

    Claim claim(long id, Proof proof);

    CompleteResult complete(long id, CompleteRequest request);

    void fail(long id, String reason);

    void sync(SyncRequest request);

    /** Mở yêu cầu nhập PIN trên web bệnh nhân. */
    void pinRequest(long id, PinRequest request);

    /** Hỏi xem bệnh nhân đã nhập PIN trên web chưa. */
    PinReply pinPoll(long id);

    /** Bệnh nhân chọn nhập PIN tại quầy, đóng yêu cầu trên web. */
    void pinLocal(long id);
}
