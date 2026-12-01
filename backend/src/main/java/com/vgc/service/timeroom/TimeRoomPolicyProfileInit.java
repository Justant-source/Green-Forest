package com.vgc.service.timeroom;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** 활성 프로필이 dev 일 때만 TIME_ROOM_OPEN_ALL 환경변수를 인정하도록 TimeRoomPolicy 에 알린다. */
@Component
public class TimeRoomPolicyProfileInit {

    public TimeRoomPolicyProfileInit(Environment env) {
        TimeRoomPolicy.setOpenAllAllowed(env.acceptsProfiles(Profiles.of("dev")));
    }
}
