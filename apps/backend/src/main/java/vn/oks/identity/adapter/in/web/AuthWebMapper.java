package vn.oks.identity.adapter.in.web;

import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import vn.oks.identity.adapter.in.web.AuthDtos.MeResponse;
import vn.oks.identity.application.CurrentUserView;

/** From what the application layer answers to what the web layer sends. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface AuthWebMapper {

    MeResponse toResponse(CurrentUserView view);
}
