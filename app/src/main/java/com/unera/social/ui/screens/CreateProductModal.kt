package com.unera.social.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.unera.social.model.User
import com.unera.social.ui.components.FeatheredIcons
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily

// Color tokens reactive to Light / Dark theme — matching CreateEventModal
private val ProductPageBg: Color @Composable get() = AppColors.bgScreen
private val ProductTopBarBg: Color @Composable get() = AppColors.headerBg
private val ProductCardBg: Color @Composable get() = AppColors.bgCard
private val ProductInputBg: Color @Composable get() = if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B)
private val ProductBorderColor: Color @Composable get() = AppColors.borderStrong
private val ProductBrandBlue = Color(0xFF1877F2)
private val ProductTextPrimary: Color @Composable get() = AppColors.textPrimary
private val ProductTextSecondary: Color @Composable get() = AppColors.textSecondary

/**
 * Modern full-screen Create Listing modal matching CreateEventModal aesthetics:
 * crisp bold section typography, zero instructional clutter, no default phone number,
 * and instant dismiss on Publish so background upload progress appears on top of MarketPoint.
 */
@Composable
fun CreateProductDialog(
    currentUser: User? = null,
    onDismiss: () -> Unit,
    onSubmit: (
        title: String,
        price: Double,
        discountPrice: Double?,
        category: String,
        location: String,
        country: String,
        description: String,
        imageUrl: String,
        images: List<String>,
        phone: String
    ) -> Unit
) {
    val userCountry = remember(currentUser?.location) { resolveUserCountry(currentUser?.location) }
    val currencySymbol = remember(userCountry.code) { getCurrencyLabel(userCountry.code) }

    var title by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var discountPriceText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("electronics") }
    var location by remember {
        mutableStateOf(currentUser?.location?.ifBlank { "Dar es Salaam, Tanzania" } ?: "Dar es Salaam, Tanzania")
    }
    var description by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var imagesList by remember { mutableStateOf(listOf<String>()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val scrollState = rememberScrollState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            imagesList = (imagesList + uris.map { it.toString() }).distinct().take(10)
            errorMessage = null
        }
    }

    fun submitListing() {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            errorMessage = "Product name is required"
            return
        }

        val normalizedPrice = priceText.replace(",", "").trim()
        val priceVal = normalizedPrice.toDoubleOrNull()
        if (priceVal == null || priceVal <= 0.0) {
            errorMessage = "Please enter a valid price"
            return
        }

        val normalizedDiscount = discountPriceText.replace(",", "").trim()
        val discountVal = if (normalizedDiscount.isNotEmpty()) {
            val parsed = normalizedDiscount.toDoubleOrNull()
            if (parsed == null || parsed <= 0.0) {
                errorMessage = "Please enter a valid discount price"
                return
            }
            parsed
        } else {
            null
        }

        val finalImages = if (imagesList.isNotEmpty()) {
            imagesList
        } else {
            listOf("https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f?w=800")
        }

        errorMessage = null
        onSubmit(
            cleanTitle,
            priceVal,
            discountVal,
            category,
            location.trim(),
            userCountry.code,
            description.trim(),
            finalImages.first(),
            finalImages,
            phone.trim()
        )
        // Close immediately so user can continue browsing while progress shows on top of MarketPoint
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ProductPageBg)
                .testTag("create_product_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Top Bar matching CreateEventModal
                Surface(
                    color = ProductTopBarBg,
                    modifier = Modifier.fillMaxWidth(),
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(58.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("create_product_back_btn")
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Text(
                            text = "Create Listing",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp,
                            letterSpacing = (-0.2).sp,
                            color = AppColors.headerText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        )

                        TextButton(
                            onClick = { submitListing() },
                            modifier = Modifier.testTag("create_product_submit_top_btn")
                        ) {
                            Text(
                                text = "Publish",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = if (AppColors.isLight) Color.White else ProductBrandBlue
                            )
                        }
                    }
                }

                HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)

                // Scrollable Form Content
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 18.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Error Banner
                    AnimatedVisibility(visible = errorMessage != null) {
                        Surface(
                            color = AppColors.dangerBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AppColors.dangerText.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Error",
                                    tint = AppColors.dangerText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = errorMessage ?: "",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.dangerText,
                                    fontSize = 13.5.sp
                                )
                            }
                        }
                    }

                    // 1. Photos Section matching CreateEventModal Cover Photo style
                    Column {
                        ProductSectionLabel(text = "Photos")

                        if (imagesList.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, ProductBorderColor, RoundedCornerShape(16.dp))
                                    .background(ProductCardBg)
                                    .clickable {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                    .testTag("product_photo_picker")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .background(AppColors.bgChip, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoCamera,
                                            contentDescription = null,
                                            tint = ProductBrandBlue,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "Add Photos",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = ProductTextPrimary
                                    )
                                }
                            }
                        } else {
                            // Primary Cover Photo Preview
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, ProductBorderColor, RoundedCornerShape(16.dp))
                                    .background(ProductCardBg)
                                    .clickable {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                    .testTag("product_photo_picker")
                            ) {
                                AsyncImage(
                                    model = imagesList.first(),
                                    contentDescription = "Listing cover photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = 0.45f)
                                                )
                                            )
                                        )
                                )

                                Surface(
                                    color = Color.Black.copy(alpha = 0.68f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (imagesList.size == 1) "Cover • 1 photo" else "Cover • ${imagesList.size} photos",
                                        fontFamily = InterFontFamily,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { imagesList = imagesList.drop(1) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(Color.Black.copy(alpha = 0.68f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Remove cover photo",
                                            tint = Color.White,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Thumbnails & Add More Strip
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (imagesList.size < 10) {
                                    item(key = "add_more_photos") {
                                        Surface(
                                            onClick = {
                                                photoPickerLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            color = ProductCardBg,
                                            border = BorderStroke(1.dp, ProductBorderColor),
                                            modifier = Modifier.size(76.dp)
                                        ) {
                                            Column(
                                                verticalArrangement = Arrangement.Center,
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.AddPhotoAlternate,
                                                    contentDescription = "Add more photos",
                                                    tint = ProductBrandBlue,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "Add",
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.5.sp,
                                                    color = ProductBrandBlue
                                                )
                                            }
                                        }
                                    }
                                }

                                itemsIndexed(
                                    items = imagesList,
                                    key = { index, uri -> "${index}_$uri" }
                                ) { idx, uri ->
                                    Box(
                                        modifier = Modifier
                                            .size(76.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(
                                                width = if (idx == 0) 2.dp else 1.dp,
                                                color = if (idx == 0) ProductBrandBlue else ProductBorderColor,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                    ) {
                                        AsyncImage(
                                            model = uri,
                                            contentDescription = "Product photo ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        IconButton(
                                            onClick = {
                                                imagesList = imagesList.filterIndexed { i, _ -> i != idx }
                                            },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 8.dp, y = (-8).dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .background(Color.Black.copy(alpha = 0.72f), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Remove photo",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Product Name Input
                    Column {
                        ProductSectionLabel(text = "Product Name")
                        OutlinedTextField(
                            value = title,
                            onValueChange = {
                                title = it
                                if (errorMessage != null) errorMessage = null
                            },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "Item title",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = ProductTextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ProductInputBg,
                                unfocusedContainerColor = ProductInputBg,
                                focusedBorderColor = ProductBrandBlue,
                                unfocusedBorderColor = ProductBorderColor,
                                focusedTextColor = ProductTextPrimary,
                                unfocusedTextColor = ProductTextPrimary,
                                cursorColor = ProductBrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("product_title_input")
                        )
                    }

                    // 3. Price & Discount Price Row (styled like Date & Time in CreateEventModal)
                    Column {
                        ProductSectionLabel(text = "Pricing")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = priceText,
                                onValueChange = {
                                    priceText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }
                                    if (errorMessage != null) errorMessage = null
                                },
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                ),
                                label = {
                                    Text(
                                        text = "Price",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                },
                                placeholder = {
                                    Text(
                                        text = "0",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = ProductTextSecondary.copy(alpha = 0.75f)
                                    )
                                },
                                prefix = {
                                    Text(
                                        text = "$currencySymbol ",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = ProductBrandBlue,
                                        fontSize = 14.5.sp
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next
                                ),
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ProductInputBg,
                                    unfocusedContainerColor = ProductInputBg,
                                    focusedBorderColor = ProductBrandBlue,
                                    unfocusedBorderColor = ProductBorderColor,
                                    focusedTextColor = ProductTextPrimary,
                                    unfocusedTextColor = ProductTextPrimary,
                                    focusedLabelColor = ProductBrandBlue,
                                    unfocusedLabelColor = ProductTextSecondary,
                                    cursorColor = ProductBrandBlue
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("product_price_input")
                            )

                            OutlinedTextField(
                                value = discountPriceText,
                                onValueChange = {
                                    discountPriceText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }
                                    if (errorMessage != null) errorMessage = null
                                },
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                ),
                                label = {
                                    Text(
                                        text = "Discount",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                },
                                placeholder = {
                                    Text(
                                        text = "Optional",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = ProductTextSecondary.copy(alpha = 0.75f)
                                    )
                                },
                                prefix = {
                                    Text(
                                        text = "$currencySymbol ",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = ProductTextSecondary,
                                        fontSize = 14.5.sp
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next
                                ),
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ProductInputBg,
                                    unfocusedContainerColor = ProductInputBg,
                                    focusedBorderColor = ProductBrandBlue,
                                    unfocusedBorderColor = ProductBorderColor,
                                    focusedTextColor = ProductTextPrimary,
                                    unfocusedTextColor = ProductTextPrimary,
                                    focusedLabelColor = ProductBrandBlue,
                                    unfocusedLabelColor = ProductTextSecondary,
                                    cursorColor = ProductBrandBlue
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("product_discount_price_input")
                            )
                        }
                    }

                    // 4. Category Chips
                    Column {
                        ProductSectionLabel(text = "Category")
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(WEB_MARKETPLACE_CATEGORIES.filter { it.id != "all" }) { cat ->
                                val isSelected = category.equals(cat.id, ignoreCase = true)
                                Surface(
                                    onClick = { category = cat.id },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSelected) AppColors.bgBlueTint else ProductCardBg,
                                    border = BorderStroke(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) ProductBrandBlue else AppColors.border
                                    ),
                                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = cat.name,
                                            fontFamily = InterFontFamily,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            color = if (isSelected) ProductBrandBlue else ProductTextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Location
                    Column {
                        ProductSectionLabel(text = "Location")
                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "City or neighborhood",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = ProductTextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = "Location",
                                    tint = ProductBrandBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (location.isNotEmpty()) {
                                    IconButton(onClick = { location = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Clear location",
                                            tint = ProductTextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ProductInputBg,
                                unfocusedContainerColor = ProductInputBg,
                                focusedBorderColor = ProductBrandBlue,
                                unfocusedBorderColor = ProductBorderColor,
                                focusedTextColor = ProductTextPrimary,
                                unfocusedTextColor = ProductTextPrimary,
                                cursorColor = ProductBrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("product_location_input")
                        )
                    }

                    // 6. Country Pill (clean — zero instructional text)
                    Column {
                        ProductSectionLabel(text = "Country")
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ProductCardBg,
                            border = BorderStroke(1.dp, ProductBorderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = userCountry.flag,
                                        fontSize = 20.sp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = userCountry.name,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = ProductTextPrimary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ProductBrandBlue.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = currencySymbol,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                        color = if (AppColors.isLight) ProductBrandBlue else Color(0xFF38BDF8),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 7. Description
                    Column {
                        ProductSectionLabel(text = "Description")
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "About this item",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = ProductTextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            shape = RoundedCornerShape(14.dp),
                            minLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ProductInputBg,
                                unfocusedContainerColor = ProductInputBg,
                                focusedBorderColor = ProductBrandBlue,
                                unfocusedBorderColor = ProductBorderColor,
                                focusedTextColor = ProductTextPrimary,
                                unfocusedTextColor = ProductTextPrimary,
                                cursorColor = ProductBrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 116.dp)
                                .testTag("product_desc_input")
                        )
                    }

                    // 8. Phone Number (no default value)
                    Column {
                        ProductSectionLabel(text = "Phone Number")
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    text = "Phone number",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = ProductTextSecondary.copy(alpha = 0.75f),
                                    fontSize = 14.5.sp
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Phone,
                                    contentDescription = "Phone number",
                                    tint = ProductBrandBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (phone.isNotEmpty()) {
                                    IconButton(onClick = { phone = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Clear phone number",
                                            tint = ProductTextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Done
                            ),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ProductInputBg,
                                unfocusedContainerColor = ProductInputBg,
                                focusedBorderColor = ProductBrandBlue,
                                unfocusedBorderColor = ProductBorderColor,
                                focusedTextColor = ProductTextPrimary,
                                unfocusedTextColor = ProductTextPrimary,
                                cursorColor = ProductBrandBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("product_phone_input")
                        )
                    }

                    // 9. Seller Card matching CreateEventModal Organizer Card
                    if (currentUser != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ProductCardBg,
                            border = BorderStroke(1.dp, ProductBorderColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = currentUser.profileImageUrl.ifBlank {
                                        "https://ui-avatars.com/api/?name=${currentUser.name}&background=1877F2&color=fff&bold=true"
                                    },
                                    contentDescription = "Seller",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(ProductInputBg)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = currentUser.name.ifBlank { "Seller" },
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = ProductTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "MarketPoint Seller",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = ProductTextSecondary
                                    )
                                }
                            }
                        }
                    }

                    // 10. Bottom Publish Button matching CreateEventModal
                    Button(
                        onClick = { submitListing() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ProductBrandBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("submit_product_btn")
                    ) {
                        Text(
                            text = "Publish Listing",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ProductSectionLabel(text: String) {
    Text(
        text = text,
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp,
        color = ProductTextPrimary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}
