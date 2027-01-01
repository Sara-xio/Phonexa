package com.example.smartcontacts.adapter;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.smartcontacts.R;
import com.example.smartcontacts.databinding.ItemContactBinding;
import com.example.smartcontacts.model.ContactModel;
import com.example.smartcontacts.util.ContactPhotoLoader;

import java.util.Objects;

/**
 * RecyclerView adapter for displaying real device contacts with circular photos
 * or initials fallback, name, and caller-protection badges. Phone numbers remain
 * available on {@link ContactModel} for search, calling, and contact details.
 */
public class ContactAdapter extends ListAdapter<ContactModel, ContactAdapter.ContactViewHolder> {

    public interface OnContactInteractionListener {
        void onContactClick(@NonNull ContactModel contact);

        void onQuickCallClick(@NonNull ContactModel contact);
    }

    private final OnContactInteractionListener listener;
    private boolean showPhotos = true;
    private boolean showEmails = false;

    private static final DiffUtil.ItemCallback<ContactModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<ContactModel>() {
                @Override
                public boolean areItemsTheSame(@NonNull ContactModel oldItem, @NonNull ContactModel newItem) {
                    return oldItem.getId() == newItem.getId();
                }

                @Override
                public boolean areContentsTheSame(@NonNull ContactModel oldItem, @NonNull ContactModel newItem) {
                    return Objects.equals(oldItem.getName(), newItem.getName())
                            && Objects.equals(oldItem.getPhoneNumber(), newItem.getPhoneNumber())
                            && Objects.equals(oldItem.getPhoneNumbers(), newItem.getPhoneNumbers())
                            && Objects.equals(oldItem.getEmail(), newItem.getEmail())
                            && Objects.equals(oldItem.getPhotoUri(), newItem.getPhotoUri())
                            && oldItem.isSpam() == newItem.isSpam()
                            && oldItem.isBlocked() == newItem.isBlocked()
                            && oldItem.isStarred() == newItem.isStarred();
                }
            };

    public ContactAdapter(@NonNull OnContactInteractionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setDisplayOptions(boolean showPhotos, boolean showEmails) {
        if (this.showPhotos != showPhotos || this.showEmails != showEmails) {
            this.showPhotos = showPhotos;
            this.showEmails = showEmails;
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @NonNull
    @Override
    public ContactViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemContactBinding binding = ItemContactBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ContactViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ContactViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    class ContactViewHolder extends RecyclerView.ViewHolder {
        private final ItemContactBinding binding;

        ContactViewHolder(@NonNull ItemContactBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ContactModel contact) {
            Context context = binding.getRoot().getContext();
            String displayName = contact.getDisplayName();

            binding.tvContactName.setText(displayName);

            boolean hasPhone = !TextUtils.isEmpty(contact.getPhoneNumber());
            binding.tvContactPhone.setVisibility(View.GONE);
            binding.tvContactPhone.setText("");
            binding.btnQuickCall.setVisibility(hasPhone ? View.VISIBLE : View.GONE);

            boolean hasEmail = showEmails && !TextUtils.isEmpty(contact.getEmail());
            binding.tvContactEmail.setVisibility(hasEmail ? View.VISIBLE : View.GONE);
            binding.tvContactEmail.setText(contact.getEmail());

            binding.tvContactInitials.setText(contact.getInitials());
            if (showPhotos) {
                ContactPhotoLoader.load(
                        context,
                        contact.getPhotoUri(),
                        binding.ivContactPhoto,
                        binding.tvContactInitials
                );
            } else {
                ContactPhotoLoader.load(
                        context,
                        null,
                        binding.ivContactPhoto,
                        binding.tvContactInitials
                );
            }

            if (contact.isBlocked()) {
                binding.tvContactBadge.setVisibility(View.VISIBLE);
                binding.tvContactBadge.setText(R.string.badge_blocked);
                binding.tvContactBadge.setTextColor(ContextCompat.getColor(context, R.color.spam_red));
            } else if (contact.isSpam()) {
                binding.tvContactBadge.setVisibility(View.VISIBLE);
                binding.tvContactBadge.setText(R.string.badge_spam);
                binding.tvContactBadge.setTextColor(ContextCompat.getColor(context, R.color.spam_red));
            } else if (contact.isStarred()) {
                binding.tvContactBadge.setVisibility(View.VISIBLE);
                binding.tvContactBadge.setText(R.string.badge_vip);
                binding.tvContactBadge.setTextColor(ContextCompat.getColor(context, R.color.vip_gold));
            } else {
                binding.tvContactBadge.setVisibility(View.GONE);
            }

            binding.getRoot().setOnClickListener(v -> listener.onContactClick(contact));
            binding.btnQuickCall.setOnClickListener(v -> listener.onQuickCallClick(contact));
        }
    }
}
